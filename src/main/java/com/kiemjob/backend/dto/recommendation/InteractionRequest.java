package com.kiemjob.backend.dto.recommendation;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Positive;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

@Getter
@Setter
@NoArgsConstructor
@AllArgsConstructor
@Builder
public class InteractionRequest {

    @NotNull(message = "Job ID không được để trống")
    @Positive(message = "Job ID phải lớn hơn 0")
    private Long jobId;

    @NotBlank(message = "Loại hành động không được để trống")
    @Pattern(
        regexp = "^(VIEW|SEARCH_CLICK|SAVE|APPLY)$",
        message = "Loại hành động phải là một trong: VIEW, SEARCH_CLICK, SAVE, APPLY"
    )
    private String actionType;
}
