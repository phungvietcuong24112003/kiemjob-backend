
package com.kiemjob.backend.config;

import com.kiemjob.backend.service.ConversationService;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.messaging.Message;
import org.springframework.messaging.MessageChannel;
import org.springframework.messaging.simp.stomp.StompCommand;
import org.springframework.messaging.simp.stomp.StompHeaderAccessor;
import org.springframework.messaging.support.ChannelInterceptor;
import org.springframework.messaging.support.MessageHeaderAccessor;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.stereotype.Component;

import java.security.Principal;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

@Component
public class StompChannelInterceptor implements ChannelInterceptor {

    private static final Logger log = LoggerFactory.getLogger(StompChannelInterceptor.class);

    private static final Pattern CONVERSATION_TOPIC =
            Pattern.compile("^/topic/conversations/(\\d+)$");

    private static final String USER_NOTIFICATION_QUEUE =
            "/user/queue/messages";

    private static final String USER_SYSTEM_NOTIFICATION_QUEUE =
            "/user/queue/notifications";

    private static final String USER_CALL_QUEUE =
            "/user/queue/calls";

    private final ConversationService conversationService;

    public StompChannelInterceptor(
            ConversationService conversationService
    ) {
        this.conversationService = conversationService;
    }

    @Override
    public Message<?> preSend(
            Message<?> message,
            MessageChannel channel
    ) {
        StompHeaderAccessor accessor =
                MessageHeaderAccessor.getAccessor(
                        message,
                        StompHeaderAccessor.class
                );

        if (accessor == null || accessor.getCommand() == null) {
            return message;
        }

        StompCommand command = accessor.getCommand();

        // 1. Xác thực khi kết nối WebSocket
        if (command == StompCommand.CONNECT) {

            Map<String, Object> attributes =
                    accessor.getSessionAttributes();

            if (attributes == null) {
                throw new AccessDeniedException(
                        "Phiên WebSocket không hợp lệ"
                );
            }

            Object emailValue = attributes.get("wsEmail");
            Object roleValue = attributes.get("wsRole");

            if (!(emailValue instanceof String email)
                    || email.isBlank()
                    || !(roleValue instanceof String role)
                    || !List.of(
                            "candidate",
                            "recruiter",
                            "admin"
                    ).contains(role)) {

                throw new AccessDeniedException(
                        "Không xác thực được phiên WebSocket"
                );
            }

            String normalizedEmail = email.trim().toLowerCase(Locale.ROOT);
            String normalizedRole = role.trim().toLowerCase(Locale.ROOT);

            var authentication =
                    new UsernamePasswordAuthenticationToken(
                            normalizedEmail,
                            null,
                            List.of(
                                    new SimpleGrantedAuthority(
                                            "ROLE_" +
                                            normalizedRole.toUpperCase(Locale.ROOT)
                                    )
                            )
                    );

            accessor.setUser(authentication);
            log.info("[STOMP CONNECT] Xác thực STOMP thành công cho user: {}, role: {}", normalizedEmail, normalizedRole);
        }

        // 2. Kiểm tra quyền đăng ký nhận tin
        if (command == StompCommand.SUBSCRIBE) {

            Principal principal = accessor.getUser();
            String destination = accessor.getDestination();

            if (principal == null || destination == null) {
                throw new AccessDeniedException(
                        "Không xác định được người dùng hoặc kênh nhận"
                );
            }

            // Cho phép đăng ký kênh thông báo chuông cho tất cả người dùng hợp lệ
            if (USER_SYSTEM_NOTIFICATION_QUEUE.equals(destination)) {
                log.info("[STOMP SUBSCRIBE] Người dùng {} đăng ký kênh thông báo chuông {}", principal.getName(), destination);
                return message;
            }

            // Cho phép đăng ký kênh sự kiện cuộc gọi video cho tất cả người dùng hợp lệ
            if (USER_CALL_QUEUE.equals(destination)) {
                log.info("[STOMP SUBSCRIBE] Người dùng {} đăng ký kênh nhận cuộc gọi {}", principal.getName(), destination);
                return message;
            }

            // Cho phép đăng ký kênh thông báo riêng cho Candidate và Recruiter (Admin không dùng chat)
            if (USER_NOTIFICATION_QUEUE.equals(destination)) {
                boolean isChatUser = false;
                if (principal instanceof Authentication auth) {
                    isChatUser = auth.getAuthorities().stream().anyMatch(a ->
                            "ROLE_CANDIDATE".equals(a.getAuthority()) ||
                            "ROLE_RECRUITER".equals(a.getAuthority())
                    );
                }
                if (!isChatUser) {
                    Map<String, Object> attrs = accessor.getSessionAttributes();
                    if (attrs != null) {
                        Object wsRole = attrs.get("wsRole");
                        isChatUser = "candidate".equalsIgnoreCase(String.valueOf(wsRole)) ||
                                     "recruiter".equalsIgnoreCase(String.valueOf(wsRole));
                    }
                }

                if (!isChatUser) {
                    throw new AccessDeniedException(
                            "Tài khoản không có quyền đăng ký kênh thông báo tin nhắn"
                    );
                }

                log.info("[STOMP SUBSCRIBE] Người dùng {} đăng ký kênh thông báo riêng {}", principal.getName(), destination);
                return message;
            }

            // Giữ nguyên kiểm tra quyền truy cập cuộc hội thoại
            Matcher matcher =
                    CONVERSATION_TOPIC.matcher(destination);

            if (!matcher.matches()) {
                throw new AccessDeniedException(
                        "Destination nhận tin không được phép"
                );
            }

            Long conversationId =
                    Long.valueOf(matcher.group(1));

            conversationService.getConversation(
                    conversationId,
                    principal.getName()
            );
        }

        // 3. Kiểm tra quyền gửi tin nhắn
        if (command == StompCommand.SEND) {

            String destination = accessor.getDestination();

            if (!"/app/chat.send".equals(destination)) {
                throw new AccessDeniedException(
                        "Destination gửi tin không được phép"
                );
            }

            // Đảm bảo người gửi đã được xác thực
            if (accessor.getUser() == null) {

                Map<String, Object> attrs =
                        accessor.getSessionAttributes();

                if (attrs != null) {

                    Object emailValue = attrs.get("wsEmail");
                    Object roleValue = attrs.get("wsRole");

                    if (emailValue instanceof String email
                            && !email.isBlank()
                            && roleValue instanceof String role
                            && List.of(
                                    "candidate",
                                    "recruiter",
                                    "admin"
                            ).contains(role.trim().toLowerCase(Locale.ROOT))) {

                        String normalizedEmail = email.trim().toLowerCase(Locale.ROOT);
                        String normalizedRole = role.trim().toLowerCase(Locale.ROOT);

                        var auth =
                                new UsernamePasswordAuthenticationToken(
                                        normalizedEmail,
                                        null,
                                        List.of(
                                                new SimpleGrantedAuthority(
                                                        "ROLE_" +
                                                        normalizedRole.toUpperCase(Locale.ROOT)
                                                )
                                        )
                                );

                        accessor.setUser(auth);

                    } else {
                        throw new AccessDeniedException(
                                "Không xác thực được phiên WebSocket"
                        );
                    }

                } else {
                    throw new AccessDeniedException(
                            "Phiên WebSocket không hợp lệ"
                    );
                }
            }
        }

        return message;
    }
}
