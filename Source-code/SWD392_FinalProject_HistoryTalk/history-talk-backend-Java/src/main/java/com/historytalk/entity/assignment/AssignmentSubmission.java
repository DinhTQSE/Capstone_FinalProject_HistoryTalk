package com.historytalk.entity.assignment;

import com.historytalk.entity.enums.SubmissionStatus;
import com.historytalk.entity.user.User;
import jakarta.persistence.*;
import lombok.*;
import org.hibernate.annotations.CreationTimestamp;
import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.annotations.UpdateTimestamp;
import org.hibernate.annotations.UuidGenerator;
import org.hibernate.type.SqlTypes;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.UUID;

@Entity
@Table(name = "assignment_submission", schema = "historical_schema",
       uniqueConstraints = {@UniqueConstraint(name = "uq_assignment_student", columnNames = {"assignment_id", "student_id"})})
@Getter
@Setter
@NoArgsConstructor
@AllArgsConstructor
@Builder
public class AssignmentSubmission {

    @Id
    @GeneratedValue
    @UuidGenerator
    @Column(name = "id", columnDefinition = "uuid", updatable = false, nullable = false)
    private UUID id;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "assignment_id", nullable = false)
    private Assignment assignment;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "student_id", nullable = false)
    private User student;

    @Enumerated(EnumType.STRING)
    @Builder.Default
    @Column(name = "status", length = 20, nullable = false)
    private SubmissionStatus status = SubmissionStatus.NOT_STARTED;

    @Column(name = "score", precision = 4, scale = 2)
    private BigDecimal score;

    @Builder.Default
    @Column(name = "message_count", nullable = false)
    private Integer messageCount = 0;

    @Builder.Default
    @Column(name = "reading_duration_seconds", nullable = false)
    private Integer readingDurationSeconds = 0;

    @Column(name = "started_at")
    private LocalDateTime startedAt;

    @Column(name = "submitted_at")
    private LocalDateTime submittedAt;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "quiz_session_id")
    private com.historytalk.entity.quiz.QuizSession quizSession;

    @Column(name = "chat_session_id")
    private UUID chatSessionId;

    /** Phiên vấn đáp (mode = EXAM) cho Bước 2 của bài tập AI_CHAT_ROLEPLAY. */
    @Column(name = "exam_session_id")
    private UUID examSessionId;

    @Column(name = "exam_score", precision = 4, scale = 2)
    private BigDecimal examScore;

    @Column(name = "exam_correct_count")
    private Integer examCorrectCount;

    @Column(name = "exam_partial_count")
    private Integer examPartialCount;

    @Column(name = "exam_incorrect_count")
    private Integer examIncorrectCount;

    @Column(name = "exam_total_questions")
    private Integer examTotalQuestions;

    /** Độ chính xác (%) cho bài tập BATTLE_MAP_MEMORY (0.00 - 100.00). */
    @Column(name = "map_accuracy_percent", precision = 5, scale = 2)
    private BigDecimal mapAccuracyPercent;

    /** Số lần học sinh bấm "So sánh thử" (tối đa 3 lần, mỗi lần trừ 1.00 điểm). */
    @Builder.Default
    @Column(name = "map_compare_count", nullable = false)
    private Integer mapCompareCount = 0;

    @JdbcTypeCode(SqlTypes.JSON)
    @Column(name = "map_attempt_json", columnDefinition = "jsonb")
    private String mapAttemptJson;

    @JdbcTypeCode(SqlTypes.JSON)
    @Column(name = "map_result_json", columnDefinition = "jsonb")
    private String mapResultJson;

    /** Số node đã đi qua trong kịch bản Visual Novel (VISUAL_NOVEL_READING). */
    @Column(name = "vn_completed_nodes_count")
    private Integer vnCompletedNodesCount;

    @Column(name = "vn_quiz_correct_count")
    private Integer vnQuizCorrectCount;

    @Column(name = "vn_quiz_total_count")
    private Integer vnQuizTotalCount;

    @Column(name = "vn_end_node_id", length = 100)
    private String vnEndNodeId;

    @Builder.Default
    @Column(name = "tab_switch_count", nullable = false)
    private Integer tabSwitchCount = 0;

    @Builder.Default
    @Column(name = "total_away_seconds", nullable = false)
    private Integer totalAwaySeconds = 0;

    @Column(name = "last_reading_heartbeat_at")
    private LocalDateTime lastReadingHeartbeatAt;

    @Column(name = "original_score", precision = 4, scale = 2)
    private BigDecimal originalScore;

    @Enumerated(EnumType.STRING)
    @Column(name = "previous_status", length = 20)
    private SubmissionStatus previousStatus;

    @Column(name = "invalidated_at")
    private LocalDateTime invalidatedAt;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "invalidated_by")
    private User invalidatedBy;

    @Column(name = "invalidation_reason", columnDefinition = "TEXT")
    private String invalidationReason;

    @CreationTimestamp
    @Column(name = "created_at", updatable = false)
    private LocalDateTime createdAt;

    @UpdateTimestamp
    @Column(name = "updated_at")
    private LocalDateTime updatedAt;
}
