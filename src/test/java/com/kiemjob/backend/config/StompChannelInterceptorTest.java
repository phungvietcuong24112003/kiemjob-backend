package com.kiemjob.backend.config;

import com.kiemjob.backend.service.ConversationService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.messaging.Message;
import org.springframework.messaging.MessageChannel;
import org.springframework.messaging.simp.stomp.StompCommand;
import org.springframework.messaging.simp.stomp.StompHeaderAccessor;
import org.springframework.messaging.support.MessageBuilder;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.authority.SimpleGrantedAuthority;

import java.util.HashMap;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.*;

@ExtendWith(MockitoExtension.class)
class StompChannelInterceptorTest {

    @Mock
    private ConversationService conversationService;

    @Mock
    private MessageChannel messageChannel;

    @InjectMocks
    private StompChannelInterceptor interceptor;

    private Map<String, Object> sessionAttributes;

    @BeforeEach
    void setUp() {
        sessionAttributes = new HashMap<>();
    }

    @Test
    @DisplayName("SUBSCRIBE /user/queue/messages: Cho phép Candidate đăng ký")
    void subscribe_userQueueMessages_allowedForCandidate() {
        StompHeaderAccessor accessor = StompHeaderAccessor.create(StompCommand.SUBSCRIBE);
        accessor.setDestination("/user/queue/messages");
        accessor.setUser(new UsernamePasswordAuthenticationToken(
                "candidate@kiemjob.com",
                null,
                List.of(new SimpleGrantedAuthority("ROLE_CANDIDATE"))
        ));

        Message<?> message = MessageBuilder.createMessage(new byte[0], accessor.getMessageHeaders());
        Message<?> result = interceptor.preSend(message, messageChannel);

        assertThat(result).isNotNull();
    }

    @Test
    @DisplayName("SUBSCRIBE /user/queue/messages: Cho phép Recruiter đăng ký")
    void subscribe_userQueueMessages_allowedForRecruiter() {
        StompHeaderAccessor accessor = StompHeaderAccessor.create(StompCommand.SUBSCRIBE);
        accessor.setDestination("/user/queue/messages");
        accessor.setUser(new UsernamePasswordAuthenticationToken(
                "recruiter@kiemjob.com",
                null,
                List.of(new SimpleGrantedAuthority("ROLE_RECRUITER"))
        ));

        Message<?> message = MessageBuilder.createMessage(new byte[0], accessor.getMessageHeaders());
        Message<?> result = interceptor.preSend(message, messageChannel);

        assertThat(result).isNotNull();
    }

    @Test
    @DisplayName("SUBSCRIBE /user/queue/messages: Từ chối Admin đăng ký nhận thông báo chat")
    void subscribe_userQueueMessages_deniedForAdmin() {
        StompHeaderAccessor accessor = StompHeaderAccessor.create(StompCommand.SUBSCRIBE);
        accessor.setDestination("/user/queue/messages");
        accessor.setUser(new UsernamePasswordAuthenticationToken(
                "admin@kiemjob.com",
                null,
                List.of(new SimpleGrantedAuthority("ROLE_ADMIN"))
        ));

        Message<?> message = MessageBuilder.createMessage(new byte[0], accessor.getMessageHeaders());

        assertThatThrownBy(() -> interceptor.preSend(message, messageChannel))
                .isInstanceOf(AccessDeniedException.class)
                .hasMessageContaining("Tài khoản không có quyền đăng ký kênh thông báo tin nhắn");
    }

    @Test
    @DisplayName("SUBSCRIBE kênh lạ: Bị từ chối với AccessDeniedException")
    void subscribe_invalidDestination_throwsAccessDenied() {
        StompHeaderAccessor accessor = StompHeaderAccessor.create(StompCommand.SUBSCRIBE);
        accessor.setDestination("/topic/unauthorized_topic");
        accessor.setUser(new UsernamePasswordAuthenticationToken(
                "candidate@kiemjob.com",
                null,
                List.of(new SimpleGrantedAuthority("ROLE_CANDIDATE"))
        ));

        Message<?> message = MessageBuilder.createMessage(new byte[0], accessor.getMessageHeaders());

        assertThatThrownBy(() -> interceptor.preSend(message, messageChannel))
                .isInstanceOf(AccessDeniedException.class)
                .hasMessageContaining("Destination nhận tin không được phép");
    }

    @Test
    @DisplayName("SUBSCRIBE /topic/conversations/{id}: Kiểm tra quyền qua ConversationService")
    void subscribe_conversationTopic_checksAccess() {
        StompHeaderAccessor accessor = StompHeaderAccessor.create(StompCommand.SUBSCRIBE);
        accessor.setDestination("/topic/conversations/100");
        accessor.setUser(new UsernamePasswordAuthenticationToken(
                "candidate@kiemjob.com",
                null,
                List.of(new SimpleGrantedAuthority("ROLE_CANDIDATE"))
        ));

        Message<?> message = MessageBuilder.createMessage(new byte[0], accessor.getMessageHeaders());
        interceptor.preSend(message, messageChannel);

        verify(conversationService, times(1)).getConversation(100L, "candidate@kiemjob.com");
    }
}
