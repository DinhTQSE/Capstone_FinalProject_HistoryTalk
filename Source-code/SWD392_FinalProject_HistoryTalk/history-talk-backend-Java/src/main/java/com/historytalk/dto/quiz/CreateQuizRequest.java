package com.historytalk.dto.quiz;

import jakarta.validation.Valid;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.util.List;

/**
 * Request body for POST /staff/quizzes
 * Shape: { title, contextId, questions[] } — difficulty is set per question
 */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class CreateQuizRequest {

    @NotBlank(message = "Yêu cầu tiêu đề")
    private String title;

    @NotNull(message = "Yêu cầu Context ID")
    private String contextId;

    /** Optional. Must match EventEra enum: ANCIENT | MEDIEVAL | MODERN | CONTEMPORARY */
//    private String era;

    @NotEmpty(message = "Yêu cầu ít nhất một câu hỏi")
    @Valid
    private List<QuestionRequest> questions;

    private Boolean isPublished = false;

    @Min(value = 60, message = "Thời gian làm bài tối thiểu là 60 giây (1 phút)")
    @Max(value = 10800, message = "Thời gian làm bài tối đa là 10800 giây (3 giờ)")
    private Integer timeLimitSeconds;
}
