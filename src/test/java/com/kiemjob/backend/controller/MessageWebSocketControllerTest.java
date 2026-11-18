package com.kiemjob.backend.controller;

import com.kiemjob.backend.dto.conversation.MessageResponse;
import com.kiemjob.backend.dto.conversation.SendMessageRequest;
import com.kiemjob.backend.dto.conversation.WebSocketSendMessageRequest;
import com.kiemjob.backend.service.ConversationService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.messaging.simp.SimpMessagingTemplate;

import java.security.Principal;
import java.time.LocalDateTime;

import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.*;

@ExtendWith(MockitoExtension.class)
class MessageWebSocketControllerTest {

    @Mock
    private ConversationService conversationService;

    @Mock
    private SimpMessagingTemplate messagingTemplate;

    @InjectMocks
    private MessageWebSocketController controller;

    private Principal principal;
    private WebSocketSendMessageRequest request;
    private MessageResponse savedResponse;

    @BeforeEach
    void setUp() {
        principal = () -> "candidate@kiemjob.com";

        request = new WebSocketSendMessageRequest();
        request.setConversationId(100L);
        request.setContent("Xin chào nhà tuyển dụng");

        savedResponse = MessageResponse.builder()
                .id(1L)
                .conversationId(100L)
                .senderType("candidate")
                .content("Xin chào nhà tuyển dụng")
                .createdAt(LocalDateTime.now())
                .build();
    }

    @Test
    @DisplayName("sendMessage: Gửi tin nhắn thành công, phát tới topic và gửi riêng tới người nhận")
    void sendMessage_success_broadcastsToTopicAndSendsToRecipient() {
        when(conversationService.sendMessage(eq(100L), any(SendMessageRequest.class), eq("candidate@kiemjob.com")))
                .thenReturn(savedResponse);
        when(conversationService.getRecipientEmail(100L, "candidate@kiemjob.com"))
                .thenReturn("recruiter@kiemjob.com");

        controller.sendMessage(request, principal);

        // 1. Phải phát tới /topic/conversations/100
        verify(messagingTemplate, times(1)).convertAndSend(
                eq("/topic/conversations/100"),
                eq(savedResponse)
        );

        // 2. Phải gửi riêng tới người nhận /queue/messages
        verify(messagingTemplate, times(1)).convertAndSendToUser(
                eq("recruiter@kiemjob.com"),
                eq("/queue/messages"),
                eq(savedResponse)
        );

        // 3. Không được gửi cho chính mình
        verify(messagingTemplate, never()).convertAndSendToUser(
                eq("candidate@kiemjob.com"),
                anyString(),
                any()
        );
    }

    @Test
    @DisplayName("sendMessage: Khi không xác định được principal -> ném IllegalStateException")
    void sendMessage_whenPrincipalNull_throwsIllegalState() {
        assertThatThrownBy(() -> controller.sendMessage(request, null))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("Không xác định được người dùng gửi tin");

        verifyNoInteractions(conversationService);
        verifyNoInteractions(messagingTemplate);
    }

    @Test
    @DisplayName("sendMessage: Khi recipientEmail null hoặc trùng người gửi -> không gọi convertAndSendToUser")
    void sendMessage_whenRecipientMatchesSender_doesNotSendToUser() {
        when(conversationService.sendMessage(eq(100L), any(SendMessageRequest.class), eq("candidate@kiemjob.com")))
                .thenReturn(savedResponse);
        when(conversationService.getRecipientEmail(100L, "candidate@kiemjob.com"))
                .thenReturn("candidate@kiemjob.com");

        controller.sendMessage(request, principal);

        verify(messagingTemplate, times(1)).convertAndSend(
                eq("/topic/conversations/100"),
                eq(savedResponse)
        );

        verify(messagingTemplate, never()).convertAndSendToUser(anyString(), anyString(), any());
    }
}
