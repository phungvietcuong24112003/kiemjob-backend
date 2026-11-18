package com.kiemjob.backend.dto.job;

import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotNull;
import lombok.Getter;
import lombok.Setter;

@Getter
@Setter
public class RenewalJobRequest {

    @NotNull(message = "Số ngày gia hạn không được để trống")
    @Min(value = 3, message = "Số ngày gia hạn tối thiểu là 3 ngày")
    @Max(value = 90, message = "Số ngày gia hạn tối đa là 90 ngày")
    private Integer durationDays;
}
