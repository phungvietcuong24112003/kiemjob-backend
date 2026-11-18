package com.kiemjob.backend.dto.job;

import jakarta.validation.constraints.NotBlank;
import lombok.Getter;
import lombok.Setter;

@Getter
@Setter
public class ManualActivationRequest {

    @NotBlank(message = "Lý do kích hoạt đối soát không được để trống")
    private String reason;

    private Integer durationDays;
}
