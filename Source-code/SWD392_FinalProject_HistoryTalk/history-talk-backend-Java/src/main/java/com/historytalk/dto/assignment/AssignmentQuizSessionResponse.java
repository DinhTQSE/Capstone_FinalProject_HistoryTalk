package com.historytalk.dto.assignment;

import com.historytalk.dto.quiz.QuestionResponse;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.util.List;

/**
 * The one quiz session of a student's QUIZ_TEST assignment (POST /student/assignments/{id}/quiz-session).
 * Opening the assignment again returns the same session, so its time limit keeps running from the first start.
 * Times are epoch milliseconds (UTC): the client times the quiz from {@code startedAtMs}, corrected by
 * {@code serverTimeMs} for its own clock.
 */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class AssignmentQuizSessionResponse {

    private String sessionId;

    private String quizId;

    private String title;

    private List<QuestionResponse> questions;

    /** When the session started (epoch ms, UTC). */
    private Long startedAtMs;

    /** The session's time limit in seconds; null = no limit. */
    private Integer limitedTime;

    /** Server clock when this response was made (epoch ms, UTC). */
    private Long serverTimeMs;

    /** True when the session was already open (the student came back to it). */
    private boolean resumed;
}
