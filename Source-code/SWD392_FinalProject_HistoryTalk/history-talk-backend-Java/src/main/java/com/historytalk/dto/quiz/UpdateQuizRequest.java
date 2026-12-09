package com.historytalk.dto.quiz;

import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

/**
 * Request body for PUT /staff/quizzes/:quizId
 * All fields are optional (partial update of quiz metadata, NOT questions).
 * era is NOT updatable directly — it comes from the historicalContext.
 * To change era, change the contextId.
 */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class UpdateQuizRequest {

    /** null = no change */
    private String title;

    /** null = no change. Changing context also changes era. */
    private String contextId;

    /** null = no change */
    private Boolean isPublished;

    /** null = no change; 0 = clear limit (unlimited); 60..10800 = set limit in seconds */
    @Min(value = 0, message = "Thời gian làm bài không được âm (0 để bỏ giới hạn, hoặc 60–10800 giây)")
    @Max(value = 10800, message = "Thời gian làm bài tối đa là 10800 giây (3 giờ)")
    private Integer timeLimitSeconds;
}
