package com.kiemjob.backend.service;

import com.kiemjob.backend.dto.call.CallEventMessage;
import com.kiemjob.backend.dto.call.CallInitiateRequest;
import com.kiemjob.backend.dto.call.CallResponse;
import com.kiemjob.backend.entity.Account;
import com.kiemjob.backend.entity.Call;
import com.kiemjob.backend.entity.Candidate;
import com.kiemjob.backend.entity.Company;
import com.kiemjob.backend.entity.Conversation;
import com.kiemjob.backend.entity.Recruiter;
import com.kiemjob.backend.repository.AccountRepository;
import com.kiemjob.backend.repository.CallRepository;
import com.kiemjob.backend.repository.CandidateRepository;
import com.kiemjob.backend.repository.CompanyRepository;
import com.kiemjob.backend.repository.ConversationRepository;
import com.kiemjob.backend.repository.RecruiterRepository;
import lombok.RequiredArgsConstructor;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.HttpStatus;
import org.springframework.messaging.simp.SimpMessagingTemplate;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

import java.time.LocalDateTime;
import java.util.List;
import java.util.Locale;
import java.util.UUID;

@Service
@RequiredArgsConstructor
public class CallService {

    private static final Logger log = LoggerFactory.getLogger(CallService.class);

    private final CallRepository callRepository;
    private final ConversationRepository conversationRepository;
    private final AccountRepository accountRepository;
    private final CandidateRepository candidateRepository;
    private final RecruiterRepository recruiterRepository;
    private final CompanyRepository companyRepository;
    private final LiveKitTokenService liveKitTokenService;
    private final SimpMessagingTemplate messagingTemplate;

    private record UserProfile(Long accountId, String email, String name, String avatar) {}

    private UserProfile resolveUserProfile(Account account) {
        Long accId = account.getId();
        String email = account.getEmail().toLowerCase(Locale.ROOT);

        var candidate = candidateRepository.findByAccountId(accId);
        if (candidate.isPresent()) {
            Candidate c = candidate.get();
            return new UserProfile(accId, email, c.getFullname(), c.getAvatarUrl());
        }

        var recruiter = recruiterRepository.findByAccountId(accId);
        if (recruiter.isPresent()) {
            Recruiter r = recruiter.get();
            String name = r.getFullName();
            String avatar = null;
            if (r.getCompanyId() != null) {
                var comp = companyRepository.findById(r.getCompanyId());
                if (comp.isPresent()) {
                    Company company = comp.get();
                    if (company.getName() != null && !company.getName().isBlank()) {
                        name = company.getName();
                    }
                    avatar = company.getLogoUrl();
                }
            }
            return new UserProfile(accId, email, name, avatar);
        }

        return new UserProfile(accId, email, "Người dùng KiemJob", null);
    }

    private Account getAccountByEmail(String email) {
        return accountRepository.findByEmailIgnoreCase(email)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.UNAUTHORIZED, "Tài khoản không tồn tại"));
    }

    /**
     * 1. Khởi tạo cuộc gọi mới từ Conversation.
     */
    @Transactional
    public synchronized CallResponse initiateCall(CallInitiateRequest request, String callerEmail) {
        Account callerAccount = getAccountByEmail(callerEmail);
        Long callerId = callerAccount.getId();

        // Kiểm tra xem người gọi có đang trong cuộc gọi nào không
        if (callRepository.isAccountInActiveCall(callerId)) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "Bạn đang trong một cuộc gọi khác");
        }

        Conversation conversation = conversationRepository.findById(request.getConversationId())
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Không tìm thấy cuộc trò chuyện"));

        // Xác định đối phương trong conversation
        Candidate candidate = candidateRepository.findById(conversation.getCandidateId())
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Không tìm thấy hồ sơ ứng viên"));
        Recruiter recruiter = recruiterRepository.findById(conversation.getRecruiterId())
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Không tìm thấy hồ sơ nhà tuyển dụng"));

        Account receiverAccount;
        if (callerId.equals(candidate.getAccountId())) {
            receiverAccount = accountRepository.findById(recruiter.getAccountId())
                    .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Không tìm thấy tài khoản nhà tuyển dụng"));
        } else if (callerId.equals(recruiter.getAccountId())) {
            receiverAccount = accountRepository.findById(candidate.getAccountId())
                    .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Không tìm thấy tài khoản ứng viên"));
        } else {
            throw new ResponseStatusException(HttpStatus.FORBIDDEN, "Bạn không thuộc cuộc trò chuyện này");
        }

        Long receiverId = receiverAccount.getId();

        // Kiểm tra xem người nhận có đang bận cuộc gọi khác không
        if (callRepository.isAccountInActiveCall(receiverId)) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "Đối phương hiện đang bận cuộc gọi khác");
        }

        // Tạo tên phòng ngẫu nhiên duy nhất
        String roomName = "kiemjob_call_c" + conversation.getId() + "_" + UUID.randomUUID().toString().replace("-", "").substring(0, 12);

        Call call = new Call();
        call.setConversationId(conversation.getId());
        call.setCallerId(callerId);
        call.setReceiverId(receiverId);
        call.setRoomName(roomName);
        call.setStatus("RINGING");
        Call savedCall = callRepository.saveAndFlush(call);

        UserProfile callerProfile = resolveUserProfile(callerAccount);
        UserProfile receiverProfile = resolveUserProfile(receiverAccount);

        // Bắn WebSocket thông báo cuộc gọi đến cho người nhận qua /user/queue/calls
        CallEventMessage incomingEvent = CallEventMessage.builder()
                .type("INCOMING_CALL")
                .callId(savedCall.getId())
                .conversationId(conversation.getId())
                .roomName(roomName)
                .callerName(callerProfile.name())
                .callerAvatar(callerProfile.avatar())
                .build();

        log.info("[CallService] Phát sự kiện INCOMING_CALL tới: {} (callId={})", receiverProfile.email(), savedCall.getId());
        messagingTemplate.convertAndSendToUser(receiverProfile.email(), "/queue/calls", incomingEvent);

        return CallResponse.builder()
                .callId(savedCall.getId())
                .conversationId(conversation.getId())
                .roomName(roomName)
                .status("RINGING")
                .livekitUrl(liveKitTokenService.getLivekitUrl())
                .partnerName(receiverProfile.name())
                .partnerAvatar(receiverProfile.avatar())
                .build();
    }

    /**
     * 2. Người nhận chấp nhận cuộc gọi.
     * Trả về Token cho Receiver qua REST response.
     * Bắn event CALL_ACCEPTED (chỉ chứa callId, KHÔNG chứa token) cho Caller qua WebSocket.
     */
    @Transactional
    public CallResponse acceptCall(Long callId, String receiverEmail) {
        Account receiverAccount = getAccountByEmail(receiverEmail);
        Call call = callRepository.findById(callId)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Không tìm thấy cuộc gọi"));

        if (!call.getReceiverId().equals(receiverAccount.getId())) {
            throw new ResponseStatusException(HttpStatus.FORBIDDEN, "Bạn không có quyền chấp nhận cuộc gọi này");
        }

        if (!"RINGING".equals(call.getStatus())) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Cuộc gọi không còn ở trạng thái chờ");
        }

        call.setStatus("ACCEPTED");
        callRepository.saveAndFlush(call);

        UserProfile receiverProfile = resolveUserProfile(receiverAccount);
        Account callerAccount = accountRepository.findById(call.getCallerId())
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Không tìm thấy tài khoản người gọi"));
        UserProfile callerProfile = resolveUserProfile(callerAccount);

        // Sinh token cho Receiver
        String receiverToken = liveKitTokenService.createAccessToken(
                call.getRoomName(),
                String.valueOf(receiverAccount.getId()),
                receiverProfile.name()
        );

        // Bắn WebSocket CALL_ACCEPTED cho Caller (không gửi token qua socket)
        CallEventMessage acceptedEvent = CallEventMessage.builder()
                .type("CALL_ACCEPTED")
                .callId(call.getId())
                .conversationId(call.getConversationId())
                .roomName(call.getRoomName())
                .build();

        log.info("[CallService] Bắn sự kiện CALL_ACCEPTED tới Caller: {} (callId={})", callerProfile.email(), call.getId());
        messagingTemplate.convertAndSendToUser(callerProfile.email(), "/queue/calls", acceptedEvent);

        return CallResponse.builder()
                .callId(call.getId())
                .conversationId(call.getConversationId())
                .roomName(call.getRoomName())
                .status("ACCEPTED")
                .livekitUrl(liveKitTokenService.getLivekitUrl())
                .token(receiverToken)
                .partnerName(callerProfile.name())
                .partnerAvatar(callerProfile.avatar())
                .build();
    }

    /**
     * 3. Lấy LiveKit Token của chính người gọi API cho một cuộc gọi đã ACCEPTED.
     */
    @Transactional(readOnly = true)
    public CallResponse getCallToken(Long callId, String userEmail) {
        Account account = getAccountByEmail(userEmail);
        Call call = callRepository.findById(callId)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Không tìm thấy cuộc gọi"));

        boolean isCaller = call.getCallerId().equals(account.getId());
        boolean isReceiver = call.getReceiverId().equals(account.getId());

        if (!isCaller && !isReceiver) {
            throw new ResponseStatusException(HttpStatus.FORBIDDEN, "Bạn không phải thành viên của cuộc gọi này");
        }

        if (!"ACCEPTED".equals(call.getStatus())) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Cuộc gọi chưa được chấp nhận hoặc đã kết thúc");
        }

        UserProfile userProfile = resolveUserProfile(account);
        Long partnerId = isCaller ? call.getReceiverId() : call.getCallerId();
        Account partnerAccount = accountRepository.findById(partnerId)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Không tìm thấy tài khoản đối phương"));
        UserProfile partnerProfile = resolveUserProfile(partnerAccount);

        String token = liveKitTokenService.createAccessToken(
                call.getRoomName(),
                String.valueOf(account.getId()),
                userProfile.name()
        );

        return CallResponse.builder()
                .callId(call.getId())
                .conversationId(call.getConversationId())
                .roomName(call.getRoomName())
                .status(call.getStatus())
                .livekitUrl(liveKitTokenService.getLivekitUrl())
                .token(token)
                .partnerName(partnerProfile.name())
                .partnerAvatar(partnerProfile.avatar())
                .build();
    }

    /**
     * 4. Từ chối cuộc gọi (Receiver).
     */
    @Transactional
    public void rejectCall(Long callId, String receiverEmail) {
        Account receiverAccount = getAccountByEmail(receiverEmail);
        Call call = callRepository.findById(callId)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Không tìm thấy cuộc gọi"));

        if (!call.getReceiverId().equals(receiverAccount.getId())) {
            throw new ResponseStatusException(HttpStatus.FORBIDDEN, "Bạn không có quyền từ chối cuộc gọi này");
        }

        if ("RINGING".equals(call.getStatus())) {
            call.setStatus("REJECTED");
            call.setEndedAt(LocalDateTime.now());
            callRepository.saveAndFlush(call);

            Account callerAccount = accountRepository.findById(call.getCallerId()).orElse(null);
            if (callerAccount != null) {
                CallEventMessage event = CallEventMessage.builder()
                        .type("CALL_REJECTED")
                        .callId(call.getId())
                        .conversationId(call.getConversationId())
                        .build();
                messagingTemplate.convertAndSendToUser(callerAccount.getEmail().toLowerCase(Locale.ROOT), "/queue/calls", event);
            }
        }
    }

    /**
     * 5. Hủy cuộc gọi khi đang đổ chuông (Caller).
     */
    @Transactional
    public void cancelCall(Long callId, String callerEmail) {
        Account callerAccount = getAccountByEmail(callerEmail);
        Call call = callRepository.findById(callId)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Không tìm thấy cuộc gọi"));

        if (!call.getCallerId().equals(callerAccount.getId())) {
            throw new ResponseStatusException(HttpStatus.FORBIDDEN, "Bạn không có quyền hủy cuộc gọi này");
        }

        if ("RINGING".equals(call.getStatus())) {
            call.setStatus("CANCELLED");
            call.setEndedAt(LocalDateTime.now());
            callRepository.saveAndFlush(call);

            Account receiverAccount = accountRepository.findById(call.getReceiverId()).orElse(null);
            if (receiverAccount != null) {
                CallEventMessage event = CallEventMessage.builder()
                        .type("CALL_CANCELLED")
                        .callId(call.getId())
                        .conversationId(call.getConversationId())
                        .build();
                messagingTemplate.convertAndSendToUser(receiverAccount.getEmail().toLowerCase(Locale.ROOT), "/queue/calls", event);
            }
        }
    }

    /**
     * 6. Kết thúc cuộc gọi đang diễn ra.
     */
    @Transactional
    public void endCall(Long callId, String userEmail) {
        Account account = getAccountByEmail(userEmail);
        Call call = callRepository.findById(callId)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Không tìm thấy cuộc gọi"));

        boolean isCaller = call.getCallerId().equals(account.getId());
        boolean isReceiver = call.getReceiverId().equals(account.getId());

        if (!isCaller && !isReceiver) {
            throw new ResponseStatusException(HttpStatus.FORBIDDEN, "Bạn không thuộc cuộc gọi này");
        }

        if (!"ENDED".equals(call.getStatus())) {
            call.setStatus("ENDED");
            call.setEndedAt(LocalDateTime.now());
            callRepository.saveAndFlush(call);

            Long otherAccountId = isCaller ? call.getReceiverId() : call.getCallerId();
            Account otherAccount = accountRepository.findById(otherAccountId).orElse(null);

            if (otherAccount != null) {
                CallEventMessage event = CallEventMessage.builder()
                        .type("CALL_ENDED")
                        .callId(call.getId())
                        .conversationId(call.getConversationId())
                        .build();
                messagingTemplate.convertAndSendToUser(otherAccount.getEmail().toLowerCase(Locale.ROOT), "/queue/calls", event);
            }
        }
    }

    /**
     * 7. Lấy cuộc gọi đang active (dùng khi F5 hoặc mở lại trình duyệt).
     */
    @Transactional(readOnly = true)
    public CallResponse getActiveCall(String userEmail) {
        Account account = getAccountByEmail(userEmail);
        List<Call> activeCalls = callRepository.findActiveAcceptedCallsByAccountId(account.getId());

        if (activeCalls.isEmpty()) {
            return null;
        }

        Call call = activeCalls.get(0);
        return getCallToken(call.getId(), userEmail);
    }

    /**
     * 8. Tự động xử lý timeout (35s) cho các cuộc gọi đang RINGING mà không có ai trả lời.
     */
    @Scheduled(fixedDelay = 5000)
    @Transactional
    public void handleTimeoutCalls() {
        LocalDateTime threshold = LocalDateTime.now().minusSeconds(35);
        List<Call> timedOutCalls = callRepository.findTimedOutRingingCalls(threshold);

        for (Call call : timedOutCalls) {
            log.info("[CallService] Cuộc gọi #{} hết thời gian chờ (MISSED)", call.getId());
            call.setStatus("MISSED");
            call.setEndedAt(LocalDateTime.now());
            callRepository.save(call);

            CallEventMessage event = CallEventMessage.builder()
                    .type("CALL_MISSED")
                    .callId(call.getId())
                    .conversationId(call.getConversationId())
                    .build();

            accountRepository.findById(call.getCallerId())
                    .ifPresent(a -> messagingTemplate.convertAndSendToUser(a.getEmail().toLowerCase(Locale.ROOT), "/queue/calls", event));
            accountRepository.findById(call.getReceiverId())
                    .ifPresent(a -> messagingTemplate.convertAndSendToUser(a.getEmail().toLowerCase(Locale.ROOT), "/queue/calls", event));
        }
    }
}
