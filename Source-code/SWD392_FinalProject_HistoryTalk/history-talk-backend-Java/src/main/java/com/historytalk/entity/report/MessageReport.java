package com.historytalk.entity.report;

import com.historytalk.entity.chat.Message;
import com.historytalk.entity.enums.MessageReportReason;
import com.historytalk.entity.enums.MessageReportStatus;
import com.historytalk.entity.enums.UserRole;
import com.historytalk.entity.school.School;
import com.historytalk.entity.user.User;
import jakarta.persistence.*;
import lombok.*;
import org.hibernate.annotations.CreationTimestamp;
import org.hibernate.annotations.UpdateTimestamp;
import org.hibernate.annotations.UuidGenerator;

import java.time.LocalDateTime;
import java.util.UUID;

@Entity
@Table(name = "message_report")
@Getter
@Setter
@NoArgsConstructor
@AllArgsConstructor
@Builder
public class MessageReport {

    @Id
    @GeneratedValue
    @UuidGenerator
    @Column(name = "id", columnDefinition = "uuid", updatable = false, nullable = false)
    private UUID id;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "reporter_uid", nullable = false)
    private User reporter;

    @Enumerated(EnumType.STRING)
    @Column(name = "reporter_role", length = 30, nullable = false)
    private UserRole reporterRole;

    /** The reporter's school; null for a report that goes straight to the system admin. */
    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "school_id")
    private School school;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "message_id")
    private Message message;

    @Column(name = "session_id", columnDefinition = "uuid")
    private UUID sessionId;

    @Column(name = "character_name")
    private String characterName;

    @Column(name = "user_question", columnDefinition = "TEXT")
    private String userQuestion;

    @Column(name = "reported_content", columnDefinition = "TEXT")
    private String reportedContent;

    @Enumerated(EnumType.STRING)
    @Column(name = "reason", length = 30, nullable = false)
    private MessageReportReason reason;

    @Column(name = "description", length = 1000)
    private String description;

    @Enumerated(EnumType.STRING)
    @Column(name = "status", length = 30, nullable = false)
    private MessageReportStatus status;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "school_handled_by_uid")
    private User schoolHandledBy;

    @Column(name = "school_note", length = 500)
    private String schoolNote;

    @Column(name = "school_handled_at")
    private LocalDateTime schoolHandledAt;

    @Column(name = "escalated_at")
    private LocalDateTime escalatedAt;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "system_handled_by_uid")
    private User systemHandledBy;

    @Column(name = "system_note", length = 500)
    private String systemNote;

    @Column(name = "system_handled_at")
    private LocalDateTime systemHandledAt;

    @CreationTimestamp
    @Column(name = "created_at", nullable = false, updatable = false)
    private LocalDateTime createdAt;

    @UpdateTimestamp
    @Column(name = "updated_at")
    private LocalDateTime updatedAt;
}
