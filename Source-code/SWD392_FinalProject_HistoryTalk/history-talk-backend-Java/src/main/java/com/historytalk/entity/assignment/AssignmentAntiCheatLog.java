package com.historytalk.entity.assignment;

import com.historytalk.entity.enums.AntiCheatEventType;
import jakarta.persistence.*;
import lombok.*;
import org.hibernate.annotations.CreationTimestamp;
import org.hibernate.annotations.UuidGenerator;

import java.time.LocalDateTime;
import java.util.UUID;

@Entity
@Table(name = "assignment_anti_cheat_log", schema = "historical_schema")
@Getter
@Setter
@NoArgsConstructor
@AllArgsConstructor
@Builder
public class AssignmentAntiCheatLog {

    @Id
    @GeneratedValue
    @UuidGenerator
    @Column(name = "id", columnDefinition = "uuid", updatable = false, nullable = false)
    private UUID id;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "submission_id", nullable = false)
    private AssignmentSubmission submission;

    @Enumerated(EnumType.STRING)
    @Builder.Default
    @Column(name = "event_type", length = 30, nullable = false)
    private AntiCheatEventType eventType = AntiCheatEventType.TAB_SWITCH;

    @Column(name = "left_at", nullable = false)
    private LocalDateTime leftAt;

    @Column(name = "returned_at")
    private LocalDateTime returnedAt;

    @Column(name = "away_duration_seconds", nullable = false)
    private Integer awayDurationSeconds;

    @CreationTimestamp
    @Column(name = "created_at", updatable = false, nullable = false)
    private LocalDateTime createdAt;
}
