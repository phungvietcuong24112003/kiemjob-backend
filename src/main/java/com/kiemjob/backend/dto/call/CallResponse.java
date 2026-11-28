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
public class CallResponse {

    private Long callId;
    private Long conversationId;
    private String roomName;
    private String status;
    private String livekitUrl;
    private String token;
    private String partnerName;
    private String partnerAvatar;
}
