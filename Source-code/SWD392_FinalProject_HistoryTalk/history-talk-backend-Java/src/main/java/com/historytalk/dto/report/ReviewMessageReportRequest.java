package com.historytalk.dto.report;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class ReviewMessageReportRequest {

    @NotBlank(message = "Thao tác phải là RESOLVE, REJECT hoặc ESCALATE")
    private String action;

    @Size(max = 500, message = "Ghi chú tối đa 500 ký tự")
    private String note;
}
