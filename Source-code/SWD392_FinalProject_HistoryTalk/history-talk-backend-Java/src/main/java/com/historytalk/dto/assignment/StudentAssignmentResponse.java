package com.historytalk.dto.assignment;

import com.historytalk.entity.enums.AssignmentType;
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
public class StudentAssignmentResponse {

    @Schema(description = "ID bài tập")
    private UUID assignmentId;

    @Schema(description = "ID lớp học")
    private UUID classroomId;

    @Schema(description = "Tên lớp học")
    private String className;

    @Schema(description = "Tiêu đề bài tập")
    private String title;

    @Schema(description = "Mô tả / Lời dặn dò của giáo viên")
    private String description;

    @Schema(description = "Loại bài tập: CONTEXT_READING, AI_CHAT_ROLEPLAY, QUIZ_TEST, BATTLE_MAP_MEMORY, VISUAL_NOVEL_READING")
    private AssignmentType assignmentType;

    @Schema(description = "ID nội dung mục tiêu")
    private UUID targetId;

    @Schema(description = "Tên nội dung mục tiêu (Bối cảnh/Nhân vật/Quiz)")
    private String targetTitle;

    @Schema(description = "Hạn chót nộp bài")
    private LocalDateTime deadline;

    @Schema(description = "Số lượng tiêu chuẩn yêu cầu để đạt tối đa 10 điểm (tin nhắn chat Bước 1, giây đọc, hoặc % bản đồ)")
    private Integer minRequirement;

    @Schema(description = "Số câu hỏi vấn đáp Bước 2 cho bài tập AI_CHAT_ROLEPLAY (3–10)")
    private Integer examQuestionCount;

    @Schema(description = "Giới hạn thời gian làm bài cho QUIZ_TEST tính bằng giây (null = không giới hạn)")
    private Integer timeLimitSeconds;

    @Schema(description = "Trạng thái bài làm của học sinh: NOT_STARTED, IN_PROGRESS, SUBMITTED, LATE_SUBMITTED, MISSED, EXEMPTED")
    private SubmissionStatus submissionStatus;

    @Schema(description = "Điểm số quy về thang 10 (null nếu chưa có điểm)")
    private BigDecimal score;

    @Schema(description = "Số lượt đối thoại AI (nếu là AI Chat)")
    private Integer messageCount;

    @Schema(description = "Số giây đọc bối cảnh (nếu là Context Reading)")
    private Integer readingDurationSeconds;

    @Schema(description = "Thời điểm bắt đầu làm")
    private LocalDateTime startedAt;

    @Schema(description = "Thời điểm nộp bài")
    private LocalDateTime submittedAt;

    @Schema(description = "Đã quá hạn deadline hay chưa")
    private boolean isExpired;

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

    @Schema(description = "Số lần so sánh thử đã sử dụng (BATTLE_MAP_MEMORY, tối đa 3)")
    private Integer mapCompareCount;

    @Schema(description = "Bản vẽ lược đồ học sinh đã nộp để xem lại (BATTLE_MAP_MEMORY)")
    private Object mapAttempt;

    @Schema(description = "Kết quả đối chiếu lược đồ trận đánh đã nộp để xem lại (BATTLE_MAP_MEMORY)")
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
