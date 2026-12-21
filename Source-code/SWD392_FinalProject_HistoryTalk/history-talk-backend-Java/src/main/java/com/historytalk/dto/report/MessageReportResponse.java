package com.historytalk.dto.report;

import com.historytalk.entity.enums.MessageReportReason;
import com.historytalk.entity.enums.MessageReportStatus;
import com.historytalk.entity.enums.UserRole;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.time.LocalDateTime;
import java.util.UUID;

@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class MessageReportResponse {
    private UUID id;
    private UUID messageId;
    private UUID sessionId;
    private String characterName;
    private String userQuestion;
    private String reportedContent;
    private MessageReportReason reason;
    private String description;
    private MessageReportStatus status;
    private UUID reporterId;
    private String reporterName;
    private String reporterEmail;
    private UserRole reporterRole;
    private String schoolName;
    private String schoolHandledByName;
    private String schoolNote;
    private LocalDateTime schoolHandledAt;
    private LocalDateTime escalatedAt;
    private String systemHandledByName;
    private String systemNote;
    private LocalDateTime systemHandledAt;
    private LocalDateTime createdAt;
}
