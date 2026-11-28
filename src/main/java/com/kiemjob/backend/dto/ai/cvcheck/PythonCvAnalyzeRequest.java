package com.kiemjob.backend.dto.ai.cvcheck;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class PythonCvAnalyzeRequest {

    private String text;

    @Builder.Default
    private String algorithmVersion = "v1";
}
