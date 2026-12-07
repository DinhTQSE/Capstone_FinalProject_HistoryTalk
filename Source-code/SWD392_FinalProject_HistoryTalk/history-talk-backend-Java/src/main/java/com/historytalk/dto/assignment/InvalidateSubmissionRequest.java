package com.historytalk.dto.assignment;

import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.Size;
import lombok.*;

@Getter
@Setter
@NoArgsConstructor
@AllArgsConstructor
@Builder
public class InvalidateSubmissionRequest {

    @Size(max = 500, message = "Lý do hủy bài không được vượt quá 500 ký tự")
    @Schema(description = "Lý do giáo viên hủy bài làm của học sinh (tùy chọn)", example = "Phát hiện chuyển tab ra ngoài nhiều lần trong lúc làm bài")
    private String reason;
}
