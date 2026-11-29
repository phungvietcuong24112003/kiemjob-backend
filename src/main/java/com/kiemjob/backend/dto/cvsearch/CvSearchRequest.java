package com.kiemjob.backend.dto.cvsearch;

import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.Size;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.util.List;

/**
 * Yêu cầu tìm kiếm CV dành cho Nhà tuyển dụng.
 * Hỗ trợ cả câu hỏi ngôn ngữ tự nhiên (query) và các bộ lọc có cấu trúc (structured filters).
 */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class CvSearchRequest {

    @Size(max = 1000, message = "Câu tìm kiếm không được vượt quá 1000 ký tự")
    private String query;

    private String jobTitle;

    private List<String> skills;

    private Double minYears;

    private String educationLevel;

    private String location;

    private String industry;

    @Min(value = 0, message = "Trang bắt đầu từ 0")
    @Builder.Default
    private Integer page = 0;

    @Min(value = 1, message = "Số lượng kết quả tối thiểu là 1")
    @Max(value = 50, message = "Số lượng kết quả tối đa là 50")
    @Builder.Default
    private Integer size = 10;
}
