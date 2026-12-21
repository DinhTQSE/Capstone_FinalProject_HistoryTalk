package com.historytalk.service.report;

import com.historytalk.dto.PaginatedResponse;
import com.historytalk.dto.report.CreateMessageReportRequest;
import com.historytalk.dto.report.MessageReportResponse;
import com.historytalk.dto.report.ReviewMessageReportRequest;
import com.historytalk.entity.enums.MessageReportStatus;
import com.historytalk.security.UserPrincipal;
import org.springframework.data.domain.Pageable;

import java.util.UUID;

public interface MessageReportService {

    MessageReportResponse createReport(UserPrincipal principal, CreateMessageReportRequest request);

    PaginatedResponse<MessageReportResponse> getMyReports(UserPrincipal principal, Pageable pageable);

    PaginatedResponse<MessageReportResponse> getSchoolReports(UserPrincipal principal, MessageReportStatus status, Pageable pageable);

    MessageReportResponse reviewAsSchoolAdmin(UserPrincipal principal, UUID reportId, ReviewMessageReportRequest request);

    PaginatedResponse<MessageReportResponse> getSystemReports(MessageReportStatus status, Pageable pageable);

    MessageReportResponse reviewAsSystemAdmin(UserPrincipal principal, UUID reportId, ReviewMessageReportRequest request);
}
