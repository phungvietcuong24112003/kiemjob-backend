
package com.kiemjob.backend.dto.conversation;

import com.kiemjob.backend.entity.Message;
import lombok.Builder;
import lombok.Getter;

import java.time.LocalDateTime;

@Getter
@Builder
public class MessageResponse {

    private Long id;
    private Long conversationId;
    private String senderType;
    private String senderName;
    private String senderAvatar;
    private String content;
    private LocalDateTime createdAt;

    public static MessageResponse from(Message message) {
        return from(message, null, null);
    }

    public static MessageResponse from(Message message, String senderName, String senderAvatar) {
        return MessageResponse.builder()
                .id(message.getId())
                .conversationId(message.getConversationId())
                .senderType(message.getSenderType())
                .senderName(senderName)
                .senderAvatar(senderAvatar)
                .content(message.getContent())
                .createdAt(message.getCreatedAt())
                .build();
    }
}
