package com.historytalk.dto.assignment;

import com.historytalk.entity.enums.SubmissionStatus;
import io.swagger.v3.oas.annotations.media.Schema;
import lombok.*;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.UUID;

@Getter
@Setter
@NoArgsConstructor
@AllArgsConstructor
@Builder
public class StudentSubmissionResponse {

    @Schema(description = "ID bản ghi nộp bài")
    private UUID submissionId;

    @Schema(description = "ID bài tập")
    private UUID assignmentId;

    @Schema(description = "Trạng thái nộp bài: SUBMITTED, LATE_SUBMITTED")
    private SubmissionStatus status;

    @Schema(description = "Điểm số tính được trên thang điểm 10")
    private BigDecimal score;

    @Schema(description = "Số lượt trao đổi với AI (nếu là AI Chat)")
    private Integer messageCount;

    @Schema(description = "Số giây đọc bối cảnh (nếu là Context Reading)")
    private Integer readingDurationSeconds;

    @Schema(description = "Thời điểm bắt đầu làm")
    private LocalDateTime startedAt;

    @Schema(description = "Thời điểm nộp bài")
    private LocalDateTime submittedAt;

    @Schema(description = "Tổng số lần rời màn hình làm bài quá 2 giây")
    private Integer tabSwitchCount;

    @Schema(description = "Tổng thời gian rời màn hình làm bài (giây)")
    private Integer totalAwaySeconds;

    @Schema(description = "Thời điểm giáo viên hủy bài do gian lận")
    private LocalDateTime invalidatedAt;

    @Schema(description = "Lý do giáo viên hủy bài")
    private String invalidationReason;

    @Schema(description = "ID phiên làm bài kiểm tra (QUIZ_TEST)")
    private UUID quizSessionId;

    @Schema(description = "ID phiên chat Bước 1 (AI_CHAT_ROLEPLAY)")
    private UUID chatSessionId;

    @Schema(description = "ID phiên vấn đáp Bước 2 (AI_CHAT_ROLEPLAY)")
    private UUID examSessionId;

    @Schema(description = "Điểm vấn đáp Bước 2 trên thang 10 (AI_CHAT_ROLEPLAY)")
    private BigDecimal examScore;

    @Schema(description = "Số câu trả lời đúng hoàn toàn trong vấn đáp")
    private Integer examCorrectCount;

    @Schema(description = "Số câu trả lời đúng một phần trong vấn đáp")
    private Integer examPartialCount;

    @Schema(description = "Số câu trả lời sai trong vấn đáp")
    private Integer examIncorrectCount;

    @Schema(description = "Tổng số câu hỏi vấn đáp")
    private Integer examTotalQuestions;

    @Schema(description = "Độ chính xác (%) lược đồ trận đánh (BATTLE_MAP_MEMORY)")
    private BigDecimal mapAccuracyPercent;

    @Schema(description = "Số lần so sánh thử đã sử dụng (BATTLE_MAP_MEMORY)")
    private Integer mapCompareCount;

    @Schema(description = "Bản vẽ lược đồ học sinh đã nộp (BATTLE_MAP_MEMORY)")
    private Object mapAttempt;

    @Schema(description = "Kết quả chấm chi tiết lược đồ trận đánh (matches, missedIds, extraIds, answerCount, attemptCount)")
    private Object mapResult;

    @Schema(description = "Số node đã đi qua trong Visual Novel (VISUAL_NOVEL_READING)")
    private Integer vnCompletedNodesCount;

    @Schema(description = "Số câu hỏi checkpoint đúng trong Visual Novel")
    private Integer vnQuizCorrectCount;

    @Schema(description = "Tổng số câu hỏi checkpoint trên nhánh đã đi trong Visual Novel")
    private Integer vnQuizTotalCount;

    @Schema(description = "ID node kết thúc Visual Novel học sinh đã đi tới")
    private String vnEndNodeId;
}
