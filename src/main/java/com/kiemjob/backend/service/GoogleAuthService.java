package com.kiemjob.backend.service;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.kiemjob.backend.dto.auth.AccountResponse;
import com.kiemjob.backend.dto.auth.GoogleLoginRequest;
import com.kiemjob.backend.entity.Account;
import com.kiemjob.backend.entity.AccountIdentity;
import com.kiemjob.backend.entity.Candidate;
import com.kiemjob.backend.repository.AccountIdentityRepository;
import com.kiemjob.backend.repository.AccountRepository;
import com.kiemjob.backend.repository.CandidateRepository;
import com.kiemjob.backend.security.JwtService;
import com.kiemjob.backend.service.AuthService.LoginResult;

import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

import java.io.IOException;
import java.net.URI;
import java.net.URLEncoder;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.Locale;
import java.util.Map;

@Slf4j
@Service
public class GoogleAuthService {

    private static final String GOOGLE_PROVIDER = "google";
    private static final String GOOGLE_TOKEN_URL = "https://oauth2.googleapis.com/token";
    private static final String GOOGLE_USERINFO_URL = "https://www.googleapis.com/oauth2/v3/userinfo";
    private static final String GOOGLE_TOKENINFO_URL = "https://oauth2.googleapis.com/tokeninfo";

    private final AccountRepository accountRepository;
    private final AccountIdentityRepository accountIdentityRepository;
    private final CandidateRepository candidateRepository;
    private final AuthService authService;
    private final JwtService jwtService;
    private final ObjectMapper objectMapper;
    private final HttpClient httpClient;

    private final String clientId;
    private final String clientSecret;

    public GoogleAuthService(
            AccountRepository accountRepository,
            AccountIdentityRepository accountIdentityRepository,
            CandidateRepository candidateRepository,
            AuthService authService,
            JwtService jwtService,
            ObjectMapper objectMapper,
            @Value("${google.client-id:}") String clientId,
            @Value("${google.client-secret:}") String clientSecret
    ) {
        this.accountRepository = accountRepository;
        this.accountIdentityRepository = accountIdentityRepository;
        this.candidateRepository = candidateRepository;
        this.authService = authService;
        this.jwtService = jwtService;
        this.objectMapper = objectMapper;
        this.clientId = clientId;
        this.clientSecret = clientSecret;
        if (isBlank(clientId) || isBlank(clientSecret)) {
            log.warn("[GoogleAuthService] Chưa cấu hình đầy đủ GOOGLE_CLIENT_ID / GOOGLE_CLIENT_SECRET. Đăng nhập Google OAuth sẽ không khả dụng.");
        }
        this.httpClient = HttpClient.newBuilder()
                .connectTimeout(Duration.ofSeconds(10))
                .build();
    }

    @Transactional
    public LoginResult loginWithGoogle(GoogleLoginRequest request) {
        if (request == null || (isBlank(request.code()) && isBlank(request.idToken()) && isBlank(request.accessToken()))) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Thiếu thông tin xác thực Google (code, idToken hoặc accessToken).");
        }
        if (isBlank(clientId) || isBlank(clientSecret)) {
            throw new ResponseStatusException(HttpStatus.SERVICE_UNAVAILABLE, "Chưa cấu hình Google OAuth (GOOGLE_CLIENT_ID, GOOGLE_CLIENT_SECRET).");
        }

        GoogleUserProfile profile = resolveGoogleProfile(request);

        if (profile == null || isBlank(profile.email())) {
            throw new ResponseStatusException(HttpStatus.UNAUTHORIZED, "Không thể xác định thông tin tài khoản Google.");
        }

        if (!profile.emailVerified()) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Tài khoản Google này chưa được xác minh email.");
        }

        String email = profile.email().trim().toLowerCase(Locale.ROOT);
        String sub = profile.sub();

        // 1. Kiểm tra liên kết đã tồn tại qua bảng account_identities
        Account account = null;
        if (!isBlank(sub)) {
            var identityOpt = accountIdentityRepository.findByProviderAndProviderUserId(GOOGLE_PROVIDER, sub);
            if (identityOpt.isPresent()) {
                account = accountRepository.findById(identityOpt.get().getAccountId()).orElse(null);
            }
        }

        // 2. Nếu chưa liên kết qua identity, tìm theo email đã đăng ký
        if (account == null) {
            var existingAccountOpt = accountRepository.findByEmailIgnoreCase(email);
            if (existingAccountOpt.isPresent()) {
                account = existingAccountOpt.get();

                // Tạo liên kết identity mới nếu chưa có
                if (!isBlank(sub) && !accountIdentityRepository.existsByAccountIdAndProvider(account.getId(), GOOGLE_PROVIDER)) {
                    AccountIdentity newIdentity = new AccountIdentity(account.getId(), GOOGLE_PROVIDER, sub);
                    accountIdentityRepository.save(newIdentity);
                    log.info("Đã liên kết tài khoản Google (sub={}) với tài khoản ID={}", sub, account.getId());
                }
            }
        }

        // 3. Nếu tài khoản chưa từng tồn tại -> Đăng ký tài khoản mới tự động
        if (account == null) {
            String role = "candidate";
            if (request.role() != null && "recruiter".equalsIgnoreCase(request.role().trim())) {
                role = "recruiter";
            }

            account = new Account();
            account.setEmail(email);
            account.setPasswordHash(null); // Đăng nhập Google không cần password cục bộ
            account.setRole(role);
            account.setEmailVerified(true);
            account = accountRepository.saveAndFlush(account);

            if (!isBlank(sub)) {
                AccountIdentity newIdentity = new AccountIdentity(account.getId(), GOOGLE_PROVIDER, sub);
                accountIdentityRepository.save(newIdentity);
            }

            // Nếu vai trò là Ứng viên, khởi tạo hồ sơ Candidate với họ tên và ảnh đại diện từ Google
            if ("candidate".equalsIgnoreCase(role)) {
                Candidate candidate = new Candidate();
                candidate.setAccountId(account.getId());
                candidate.setFullname(deriveCandidateName(profile.name(), email));
                candidate.setAvatarUrl(profile.picture());
                candidateRepository.save(candidate);
            }

            log.info("Đã tạo mới tài khoản qua Google OAuth: email={}, role={}", email, role);
        } else {
            // Tài khoản đã có sẵn: Cập nhật email_verified = true nếu trước đó chưa xác minh
            if (!account.isEmailVerified()) {
                account.setEmailVerified(true);
                accountRepository.save(account);
            }

            // Nếu là ứng viên và chưa có avatar hoặc avatar rỗng -> Cập nhật avatar từ Google
            if ("candidate".equalsIgnoreCase(account.getRole()) && !isBlank(profile.picture())) {
                final String pictureUrl = profile.picture();
                candidateRepository.findByAccountId(account.getId()).ifPresent(candidate -> {
                    boolean updated = false;
                    if (isBlank(candidate.getAvatarUrl())) {
                        candidate.setAvatarUrl(pictureUrl);
                        updated = true;
                    }
                    if (isBlank(candidate.getFullname()) && !isBlank(profile.name())) {
                        candidate.setFullname(profile.name());
                        updated = true;
                    }
                    if (updated) {
                        candidateRepository.save(candidate);
                    }
                });
            }
        }

        boolean profileCompleted = authService.isProfileCompleted(account);
        String token = jwtService.generateToken(account);

        return new LoginResult(
                AccountResponse.of(account, profileCompleted),
                token
        );
    }

    private GoogleUserProfile resolveGoogleProfile(GoogleLoginRequest request) {
        // Trường hợp 1: Có authorization code từ Google GIS popup (initCodeClient)
        if (!isBlank(request.code())) {
            return exchangeCodeAndFetchProfile(request.code(), request.redirectUri());
        }

        // Trường hợp 2: Có access token trực tiếp (initTokenClient)
        if (!isBlank(request.accessToken())) {
            return fetchProfileWithAccessToken(request.accessToken());
        }

        // Trường hợp 3: Có idToken (JWT) từ Google One Tap / renderButton
        if (!isBlank(request.idToken())) {
            return verifyIdTokenAndFetchProfile(request.idToken());
        }

        return null;
    }

    private GoogleUserProfile exchangeCodeAndFetchProfile(String code, String redirectUri) {
        String effectiveRedirectUri = isBlank(redirectUri) ? "postmessage" : redirectUri;

        try {
            Map<String, String> params = Map.of(
                    "code", code,
                    "client_id", clientId,
                    "client_secret", clientSecret,
                    "redirect_uri", effectiveRedirectUri,
                    "grant_type", "authorization_code"
            );

            StringBuilder form = new StringBuilder();
            for (Map.Entry<String, String> entry : params.entrySet()) {
                if (!form.isEmpty()) {
                    form.append("&");
                }
                form.append(URLEncoder.encode(entry.getKey(), StandardCharsets.UTF_8))
                        .append("=")
                        .append(URLEncoder.encode(entry.getValue(), StandardCharsets.UTF_8));
            }

            HttpRequest tokenRequest = HttpRequest.newBuilder()
                    .uri(URI.create(GOOGLE_TOKEN_URL))
                    .header("Content-Type", "application/x-www-form-urlencoded")
                    .timeout(Duration.ofSeconds(10))
                    .POST(HttpRequest.BodyPublishers.ofString(form.toString()))
                    .build();

            HttpResponse<String> tokenResponse = httpClient.send(tokenRequest, HttpResponse.BodyHandlers.ofString());

            if (tokenResponse.statusCode() != 200) {
                log.error("Google token exchange failed. Status: {}, Body: {}", tokenResponse.statusCode(), tokenResponse.body());
                throw new ResponseStatusException(HttpStatus.UNAUTHORIZED, "Xác thực mã Google thất bại. Vui lòng thử lại.");
            }

            JsonNode tokenJson = objectMapper.readTree(tokenResponse.body());
            String accessToken = tokenJson.has("access_token") ? tokenJson.get("access_token").asText() : null;
            String idToken = tokenJson.has("id_token") ? tokenJson.get("id_token").asText() : null;

            if (!isBlank(accessToken)) {
                return fetchProfileWithAccessToken(accessToken);
            } else if (!isBlank(idToken)) {
                return verifyIdTokenAndFetchProfile(idToken);
            }

            throw new ResponseStatusException(HttpStatus.UNAUTHORIZED, "Google không trả về token xác thực hợp lệ.");

        } catch (IOException | InterruptedException e) {
            Thread.currentThread().interrupt();
            log.error("Lỗi khi kết nối Google OAuth Token API", e);
            throw new ResponseStatusException(HttpStatus.SERVICE_UNAVAILABLE, "Không thể kết nối đến máy chủ Google.");
        }
    }

    private GoogleUserProfile fetchProfileWithAccessToken(String accessToken) {
        try {
            HttpRequest request = HttpRequest.newBuilder()
                    .uri(URI.create(GOOGLE_USERINFO_URL))
                    .header("Authorization", "Bearer " + accessToken)
                    .timeout(Duration.ofSeconds(10))
                    .GET()
                    .build();

            HttpResponse<String> response = httpClient.send(request, HttpResponse.BodyHandlers.ofString());

            if (response.statusCode() != 200) {
                log.error("Google userinfo failed. Status: {}, Body: {}", response.statusCode(), response.body());
                throw new ResponseStatusException(HttpStatus.UNAUTHORIZED, "Không thể lấy thông tin tài khoản Google.");
            }

            JsonNode node = objectMapper.readTree(response.body());
            String sub = node.has("sub") ? node.get("sub").asText() : null;
            String email = node.has("email") ? node.get("email").asText() : null;
            String name = node.has("name") ? node.get("name").asText() : null;
            String picture = node.has("picture") ? node.get("picture").asText() : null;
            boolean emailVerified = node.has("email_verified") && node.get("email_verified").asBoolean(false);

            return new GoogleUserProfile(sub, email, name, picture, emailVerified);

        } catch (IOException | InterruptedException e) {
            Thread.currentThread().interrupt();
            log.error("Lỗi khi kết nối Google UserInfo API", e);
            throw new ResponseStatusException(HttpStatus.SERVICE_UNAVAILABLE, "Không thể kết nối đến máy chủ Google.");
        }
    }

    private GoogleUserProfile verifyIdTokenAndFetchProfile(String idToken) {
        try {
            String url = GOOGLE_TOKENINFO_URL + "?id_token=" + URLEncoder.encode(idToken, StandardCharsets.UTF_8);
            HttpRequest request = HttpRequest.newBuilder()
                    .uri(URI.create(url))
                    .timeout(Duration.ofSeconds(10))
                    .GET()
                    .build();

            HttpResponse<String> response = httpClient.send(request, HttpResponse.BodyHandlers.ofString());

            if (response.statusCode() != 200) {
                log.error("Google tokeninfo verification failed. Status: {}, Body: {}", response.statusCode(), response.body());
                throw new ResponseStatusException(HttpStatus.UNAUTHORIZED, "ID Token Google không hợp lệ hoặc đã hết hạn.");
            }

            JsonNode node = objectMapper.readTree(response.body());
            String aud = node.has("aud") ? node.get("aud").asText() : null;

            if (aud == null || !aud.equals(clientId)) {
                log.warn("Google ID Token aud mismatch. Expected: {}, Got: {}", clientId, aud);
                throw new ResponseStatusException(HttpStatus.UNAUTHORIZED, "ID Token không khớp với ứng dụng KiemJob.");
            }

            String sub = node.has("sub") ? node.get("sub").asText() : null;
            String email = node.has("email") ? node.get("email").asText() : null;
            String name = node.has("name") ? node.get("name").asText() : null;
            String picture = node.has("picture") ? node.get("picture").asText() : null;
            boolean emailVerified = node.has("email_verified") && (
                    "true".equalsIgnoreCase(node.get("email_verified").asText()) || node.get("email_verified").asBoolean(false)
            );

            return new GoogleUserProfile(sub, email, name, picture, emailVerified);

        } catch (IOException | InterruptedException e) {
            Thread.currentThread().interrupt();
            log.error("Lỗi khi xác minh Google ID Token", e);
            throw new ResponseStatusException(HttpStatus.SERVICE_UNAVAILABLE, "Không thể kết nối đến máy chủ Google.");
        }
    }

    private String deriveCandidateName(String name, String email) {
        if (!isBlank(name)) {
            return name.length() > 150 ? name.substring(0, 150) : name;
        }
        if (!isBlank(email)) {
            int at = email.indexOf('@');
            if (at > 0) {
                String sub = email.substring(0, at).trim();
                if (!sub.isBlank()) {
                    return sub.length() > 150 ? sub.substring(0, 150) : sub;
                }
            }
        }
        return "Ứng viên";
    }

    private boolean isBlank(String str) {
        return str == null || str.trim().isEmpty();
    }

    public record GoogleUserProfile(
            String sub,
            String email,
            String name,
            String picture,
            boolean emailVerified
    ) {
    }
}
