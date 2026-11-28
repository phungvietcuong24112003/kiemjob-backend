package com.kiemjob.backend.dto.call;

import jakarta.validation.constraints.NotNull;
import lombok.Getter;
import lombok.Setter;

@Getter
@Setter
public class CallInitiateRequest {

    @NotNull(message = "conversationId không được để trống")
    private Long conversationId;
}
