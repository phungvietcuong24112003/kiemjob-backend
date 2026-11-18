package com.kiemjob.backend.dto.recommendation;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;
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
public class SaveSearchHistoryRequest {

    @NotBlank(message = "Từ khóa tìm kiếm không được để trống")
    @Size(max = 255, message = "Từ khóa tìm kiếm không được vượt quá 255 ký tự")
    private String keyword;
}
