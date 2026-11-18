package com.kiemjob.backend.service;

import com.kiemjob.backend.dto.notification.NotificationResponse;
import com.kiemjob.backend.dto.notification.UnreadCountResponse;
import com.kiemjob.backend.entity.Account;
import com.kiemjob.backend.entity.Notification;
import com.kiemjob.backend.entity.NotificationType;
import com.kiemjob.backend.repository.AccountRepository;
import com.kiemjob.backend.repository.NotificationRepository;
import com.kiemjob.backend.security.CurrentUserService;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.http.HttpStatus;
import org.springframework.messaging.simp.SimpMessagingTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

import java.time.LocalDateTime;
import java.util.Locale;

@Service
@RequiredArgsConstructor
@Slf4j
public class NotificationService {

    private final NotificationRepository notificationRepository;
    private final AccountRepository accountRepository;
    private final CurrentUserService currentUserService;
    private final SimpMessagingTemplate messagingTemplate;

    @Transactional(readOnly = true)
    public Page<NotificationResponse> getMyNotifications(Pageable pageable) {
        Account account = currentUserService.requireAccount();
        return notificationRepository.findByAccountIdOrderByCreatedAtDesc(account.getId(), pageable)
                .map(this::toResponse);
    }

    @Transactional(readOnly = true)
    public UnreadCountResponse getUnreadCount() {
        Account account = currentUserService.requireAccount();
        long count = notificationRepository.countByAccountIdAndIsReadFalse(account.getId());
        return new UnreadCountResponse(count);
    }

    @Transactional
    public NotificationResponse markAsRead(Long id) {
        Account account = currentUserService.requireAccount();
        Notification notification = notificationRepository.findByIdAndAccountId(id, account.getId())
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Không tìm thấy thông báo"));

        if (!notification.isRead()) {
            notification.setRead(true);
            notification.setReadAt(LocalDateTime.now());
            notification = notificationRepository.save(notification);
        }

        return toResponse(notification);
    }

    @Transactional
    public void markAllAsRead() {
        Account account = currentUserService.requireAccount();
        notificationRepository.markAllAsRead(account.getId(), LocalDateTime.now());
    }

    @Transactional
    public void deleteNotification(Long id) {
        Account account = currentUserService.requireAccount();
        Notification notification = notificationRepository.findByIdAndAccountId(id, account.getId())
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Không tìm thấy thông báo"));
        notificationRepository.delete(notification);
    }

    @Transactional
    public NotificationResponse createNotification(
            Long accountId,
            String title,
            String content,
            NotificationType type,
            Long refId
    ) {
        if (accountId == null) {
            log.warn("[Notification] Không thể tạo thông báo: accountId bị null");
            return null;
        }

        Notification notification = new Notification();
        notification.setAccountId(accountId);
        notification.setTitle(title);
        notification.setContent(content);
        notification.setType(type != null ? type : NotificationType.SYSTEM);
        notification.setRefId(refId);
        notification.setRead(false);
        notification.setCreatedAt(LocalDateTime.now());

        Notification saved = notificationRepository.save(notification);
        NotificationResponse response = toResponse(saved);

        // Gửi push qua WebSocket tới người nhận
        try {
            accountRepository.findById(accountId).ifPresent(account -> {
                String recipientEmail = account.getEmail();
                if (recipientEmail != null && !recipientEmail.isBlank()) {
                    String destinationUser = recipientEmail.trim().toLowerCase(Locale.ROOT);
                    log.info("[WebSocket Push] Bắn thông báo chuông tới {} qua /queue/notifications (id={})",
                            destinationUser, saved.getId());
                    messagingTemplate.convertAndSendToUser(
                            destinationUser,
                            "/queue/notifications",
                            response
                    );
                }
            });
        } catch (Exception ex) {
            log.error("[WebSocket Push] Lỗi khi gửi thông báo chuông realtime: {}", ex.getMessage());
        }

        return response;
    }

    private NotificationResponse toResponse(Notification n) {
        return new NotificationResponse(
                n.getId(),
                n.getAccountId(),
                n.getTitle(),
                n.getContent(),
                n.getType(),
                n.getRefId(),
                n.isRead(),
                n.getCreatedAt(),
                n.getReadAt()
        );
    }
}
