package com.kiemjob.backend.dto.call;

import com.fasterxml.jackson.annotation.JsonInclude;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

@Getter
@Setter
@Builder
@NoArgsConstructor
@AllArgsConstructor
@JsonInclude(JsonInclude.Include.NON_NULL)
public class CallEventMessage {

    private String type; // INCOMING_CALL | CALL_ACCEPTED | CALL_REJECTED | CALL_CANCELLED | CALL_ENDED | CALL_MISSED
    private Long callId;
    private Long conversationId;
    private String roomName;
    private String callerName;
    private String callerAvatar;
}
