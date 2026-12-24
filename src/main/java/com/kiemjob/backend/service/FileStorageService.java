
package com.kiemjob.backend.service;

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.time.LocalDate;
import java.util.Locale;
import java.util.Set;
import java.util.UUID;

import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.web.multipart.MultipartFile;
import org.springframework.web.server.ResponseStatusException;

import software.amazon.awssdk.core.sync.RequestBody;
import software.amazon.awssdk.services.s3.S3Client;
import software.amazon.awssdk.services.s3.model.PutObjectRequest;
import software.amazon.awssdk.services.s3.model.S3Exception;

@Slf4j
@Service
public class FileStorageService {

    private static final long MAX_FILE_SIZE = 5 * 1024 * 1024;

    private static final Set<String> ALLOWED_TYPES = Set.of(
            "image/jpeg",
            "image/png",
            "image/webp"
    );

    private final S3Client s3Client;
    private final String bucket;
    private final String region;
    private final String accessKey;
    private final String secretKey;
    private final String uploadDir;
    private final String storageMode;
    private final String cloudFrontDomain;

    @Autowired
    public FileStorageService(
            S3Client s3Client,
            @Value("${aws.s3.bucket:kiemjob-media-2026-abc123}") String bucket,
            @Value("${aws.s3.region:ap-southeast-2}") String region,
            @Value("${aws.s3.access-key:}") String accessKey,
            @Value("${aws.s3.secret-key:}") String secretKey,
            @Value("${app.upload.dir:uploads}") String uploadDir,
            @Value("${app.storage.mode:local}") String storageMode,
            @Value("${CLOUDFRONT_DOMAIN:}") String cloudFrontDomain
    ) {
        this.s3Client = s3Client;
        this.bucket = bucket;
        this.region = region;
        this.accessKey = accessKey;
        this.secretKey = secretKey;
        this.uploadDir = uploadDir;
        this.storageMode = storageMode;
        this.cloudFrontDomain = cloudFrontDomain;
    }

    public boolean isLocalMode() {
        return !"s3".equalsIgnoreCase(
                storageMode != null ? storageMode.trim() : "local"
        );
    }

    /**
     * Generate URL for stored files.
     * Public images use CloudFront.
     * Other files retain the existing S3 URL behavior.
     */
    public String getFileUrl(String objectKey) {
        if (objectKey == null || objectKey.isBlank()) {
            return null;
        }

        // Local storage
        if (isLocalMode()) {
            return "/api/uploads/" + objectKey;
        }

        // Public images: use CloudFront CDN
        if (objectKey.startsWith("images/")) {
            if (cloudFrontDomain == null || cloudFrontDomain.isBlank()) {
                log.warn(
                        "CLOUDFRONT_DOMAIN is not configured. Falling back to S3 URL."
                );
            } else {
                String domain = cloudFrontDomain.trim()
                        .replaceFirst("^https?://", "")
                        .replaceAll("/+$", "");

                return "https://" + domain + "/" + objectKey;
            }
        }

        // Other files: preserve existing S3 URL behavior
        return String.format(
                "https://%s.s3.%s.amazonaws.com/%s",
                bucket,
                region,
                objectKey
        );
    }

    public String uploadImage(MultipartFile file) {
        if (file == null || file.isEmpty()) {
            throw new ResponseStatusException(
                    HttpStatus.BAD_REQUEST,
                    "Vui lòng chọn ảnh để tải lên"
            );
        }

        if (file.getSize() > MAX_FILE_SIZE) {
            throw new ResponseStatusException(
                    HttpStatus.BAD_REQUEST,
                    "Dung lượng ảnh tối đa là 5 MB"
            );
        }

        String contentType = file.getContentType();

        if (contentType == null
                || !ALLOWED_TYPES.contains(contentType.toLowerCase(Locale.ROOT))) {
            throw new ResponseStatusException(
                    HttpStatus.BAD_REQUEST,
                    "Chỉ chấp nhận ảnh JPEG, PNG hoặc WebP"
            );
        }

        byte[] fileBytes;

        try {
            fileBytes = file.getBytes();
        } catch (IOException e) {
            throw new ResponseStatusException(
                    HttpStatus.INTERNAL_SERVER_ERROR,
                    "Không thể đọc file ảnh",
                    e
            );
        }

        validateImageMagicBytes(
                fileBytes,
                contentType.toLowerCase(Locale.ROOT)
        );

        String extension = switch (contentType.toLowerCase(Locale.ROOT)) {
            case "image/jpeg" -> ".jpg";
            case "image/png" -> ".png";
            case "image/webp" -> ".webp";
            default -> throw new ResponseStatusException(
                    HttpStatus.BAD_REQUEST,
                    "Định dạng ảnh không hợp lệ"
            );
        };

        String objectKey = "images/"
                + LocalDate.now()
                + "/"
                + UUID.randomUUID()
                + extension;

        // Local storage mode
        if (isLocalMode()) {
            try {
                Path targetPath = Paths.get(uploadDir, objectKey);

                Files.createDirectories(targetPath.getParent());
                Files.write(targetPath, fileBytes);

                log.info(
                        "Saved image locally at {}",
                        targetPath.toAbsolutePath()
                );

                return objectKey;

            } catch (IOException e) {
                log.error(
                        "Lỗi khi lưu ảnh vào ổ đĩa cục bộ",
                        e
                );

                throw new ResponseStatusException(
                        HttpStatus.INTERNAL_SERVER_ERROR,
                        "Không thể lưu file ảnh vào hệ thống lưu trữ cục bộ.",
                        e
                );
            }
        }

        // S3 storage mode
        try (InputStream inputStream =
                     new ByteArrayInputStream(fileBytes)) {

            PutObjectRequest request = PutObjectRequest.builder()
                    .bucket(bucket)
                    .key(objectKey)
                    .contentType(contentType)
                    .build();

            s3Client.putObject(
                    request,
                    RequestBody.fromInputStream(
                            inputStream,
                            fileBytes.length
                    )
            );

            log.info(
                    "Uploaded image to S3 successfully: {}",
                    objectKey
            );

            return objectKey;

        } catch (S3Exception e) {
            log.error(
                    "Lỗi S3 khi tải ảnh lên bucket: status={}, error={}",
                    e.statusCode(),
                    e.awsErrorDetails() != null
                            ? e.awsErrorDetails().errorMessage()
                            : e.getMessage(),
                    e
            );

            throw new ResponseStatusException(
                    HttpStatus.BAD_GATEWAY,
                    "Không thể tải ảnh lên dịch vụ lưu trữ đám mây. Vui lòng thử lại sau.",
                    e
            );

        } catch (Exception e) {
            log.error(
                    "Lỗi không xác định khi lưu ảnh",
                    e
            );

            throw new ResponseStatusException(
                    HttpStatus.INTERNAL_SERVER_ERROR,
                    "Đã xảy ra lỗi khi xử lý tệp ảnh. Vui lòng thử lại sau.",
                    e
            );
        }
    }

    private void validateImageMagicBytes(
            byte[] bytes,
            String contentType
    ) {
        if (bytes == null || bytes.length < 12) {
            throw new ResponseStatusException(
                    HttpStatus.BAD_REQUEST,
                    "Tệp ảnh quá nhỏ hoặc không hợp lệ"
            );
        }

        boolean valid = switch (contentType) {
            case "image/jpeg" ->
                    bytes[0] == (byte) 0xFF
                            && bytes[1] == (byte) 0xD8
                            && bytes[2] == (byte) 0xFF;

            case "image/png" ->
                    bytes[0] == (byte) 0x89
                            && bytes[1] == (byte) 0x50
                            && bytes[2] == (byte) 0x4E
                            && bytes[3] == (byte) 0x47
                            && bytes[4] == (byte) 0x0D
                            && bytes[5] == (byte) 0x0A
                            && bytes[6] == (byte) 0x1A
                            && bytes[7] == (byte) 0x0A;

            case "image/webp" ->
                    bytes[0] == 'R'
                            && bytes[1] == 'I'
                            && bytes[2] == 'F'
                            && bytes[3] == 'F'
                            && bytes[8] == 'W'
                            && bytes[9] == 'E'
                            && bytes[10] == 'B'
                            && bytes[11] == 'P';

            default -> false;
        };

        if (!valid) {
            throw new ResponseStatusException(
                    HttpStatus.BAD_REQUEST,
                    "Chữ ký nhị phân (magic bytes) của file không khớp với định dạng ảnh "
                            + contentType
            );
        }
    }
}
