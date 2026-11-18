package com.kiemjob.backend.dto.job;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Pattern;
import lombok.Getter;
import lombok.Setter;

@Getter
@Setter
public class AdminModerateJobRequest {

    @NotBlank(message = "Quyết định kiểm duyệt không được để trống")
    @Pattern(regexp = "APPROVED|REJECTED", message = "Quyết định phải là APPROVED hoặc REJECTED")
    private String decision;

    private String reason;
}
