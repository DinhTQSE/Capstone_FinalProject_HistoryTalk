package com.historytalk.service.report;

import com.historytalk.dto.PaginatedResponse;
import com.historytalk.dto.report.CreateMessageReportRequest;
import com.historytalk.dto.report.MessageReportResponse;
import com.historytalk.dto.report.ReviewMessageReportRequest;
import com.historytalk.entity.chat.ChatSession;
import com.historytalk.entity.chat.Message;
import com.historytalk.entity.enums.MessageReportStatus;
import com.historytalk.entity.enums.UserRole;
import com.historytalk.entity.report.MessageReport;
import com.historytalk.entity.user.User;
import com.historytalk.exception.DataConflictException;
import com.historytalk.exception.InvalidRequestException;
import com.historytalk.exception.ResourceNotFoundException;
import com.historytalk.exception.UnauthorizedException;
import com.historytalk.repository.MessageRepository;
import com.historytalk.repository.UserRepository;
import com.historytalk.repository.report.MessageReportRepository;
import com.historytalk.security.UserPrincipal;
import com.historytalk.utils.SecurityUtils;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.util.List;
import java.util.UUID;

@Slf4j
@Service
@RequiredArgsConstructor
public class MessageReportServiceImpl implements MessageReportService {

    private static final String RESOLVE = "RESOLVE";
    private static final String REJECT = "REJECT";
    private static final String ESCALATE = "ESCALATE";
    private static final List<MessageReportStatus> OPEN = List.of(MessageReportStatus.PENDING_SCHOOL, MessageReportStatus.PENDING_SYSTEM);
    private static final String STILL_OPEN = "Báo lỗi trước của bạn cho câu trả lời này vẫn đang chờ xử lý.";

    private final MessageReportRepository messageReportRepository;
    private final MessageRepository messageRepository;
    private final UserRepository userRepository;

    @Override
    @Transactional
    public MessageReportResponse createReport(UserPrincipal userPrincipal, CreateMessageReportRequest request) {
        UserPrincipal principal = resolvePrincipal(userPrincipal);
        User reporter = userRepository.findById(UUID.fromString(principal.getUid()))
                .orElseThrow(() -> new ResourceNotFoundException("Không tìm thấy tài khoản người dùng"));

        // Students and teachers report to their school admin; everyone else straight to the system admin
        boolean toSchool = reporter.getSchool() != null
                && (reporter.getRole() == UserRole.SCHOOL_STUDENT || reporter.getRole() == UserRole.TEACHER);

        MessageReport report = MessageReport.builder()
                .reporter(reporter)
                .reporterRole(reporter.getRole())
                .school(toSchool ? reporter.getSchool() : null)
                .reason(request.getReason())
                .description(trimToNull(request.getDescription()))
                .status(toSchool ? MessageReportStatus.PENDING_SCHOOL : MessageReportStatus.PENDING_SYSTEM)
                .build();

        if (request.getMessageId() != null) {
            attachMessage(report, reporter, request.getMessageId());
        }

        try {
            report = messageReportRepository.saveAndFlush(report);
        } catch (DataIntegrityViolationException e) {
            throw new DataConflictException(STILL_OPEN);
        }
        log.info("Message report {} created by {} ({})", report.getId(), reporter.getUid(), report.getStatus());
        return toResponse(report);
    }

    @Override
    @Transactional(readOnly = true)
    public PaginatedResponse<MessageReportResponse> getMyReports(UserPrincipal userPrincipal, Pageable pageable) {
        UserPrincipal principal = resolvePrincipal(userPrincipal);
        return toPage(messageReportRepository.findByReporter_UidOrderByCreatedAtDesc(
                UUID.fromString(principal.getUid()), pageable));
    }

    @Override
    @Transactional(readOnly = true)
    public PaginatedResponse<MessageReportResponse> getSchoolReports(
            UserPrincipal principal, MessageReportStatus status, Pageable pageable) {
        return toPage(messageReportRepository.findBySchoolIdAndStatus(
                requireSchool(resolvePrincipal(principal)), status, pageable));
    }

    @Override
    @Transactional
    public MessageReportResponse reviewAsSchoolAdmin(UserPrincipal userPrincipal, UUID reportId, ReviewMessageReportRequest request) {
        UserPrincipal principal = resolvePrincipal(userPrincipal);
        UUID schoolId = requireSchool(principal);
        MessageReport report = lockReport(reportId);
        if (report.getSchool() == null || !schoolId.equals(report.getSchool().getId())) {
            throw new AccessDeniedException("Báo lỗi này không thuộc trường của bạn.");
        }
        if (report.getStatus() != MessageReportStatus.PENDING_SCHOOL) {
            throw new InvalidRequestException("Báo lỗi này đã được xử lý.");
        }

        String action = normalize(request.getAction());
        report.setStatus(switch (action) {
            case RESOLVE -> MessageReportStatus.RESOLVED;
            case REJECT -> MessageReportStatus.REJECTED;
            case ESCALATE -> MessageReportStatus.PENDING_SYSTEM;
            default -> throw new InvalidRequestException("Thao tác phải là RESOLVE, REJECT hoặc ESCALATE");
        });
        LocalDateTime now = LocalDateTime.now(ZoneOffset.UTC);
        report.setSchoolHandledBy(userRepository.getReferenceById(UUID.fromString(principal.getUid())));
        report.setSchoolNote(trimToNull(request.getNote()));
        report.setSchoolHandledAt(now);
        if (ESCALATE.equals(action)) {
            report.setEscalatedAt(now);
        }
        return toResponse(messageReportRepository.save(report));
    }

    @Override
    @Transactional(readOnly = true)
    public PaginatedResponse<MessageReportResponse> getSystemReports(MessageReportStatus status, Pageable pageable) {
        return toPage(messageReportRepository.findForSystemAdmin(status, pageable));
    }

    @Override
    @Transactional
    public MessageReportResponse reviewAsSystemAdmin(UserPrincipal userPrincipal, UUID reportId, ReviewMessageReportRequest request) {
        UserPrincipal principal = resolvePrincipal(userPrincipal);
        MessageReport report = lockReport(reportId);
        // A school's report the school admin has not escalated is still the school's to handle
        if (report.getStatus() != MessageReportStatus.PENDING_SYSTEM) {
            throw new InvalidRequestException("Báo lỗi này không chờ quản trị hệ thống xử lý.");
        }

        report.setStatus(switch (normalize(request.getAction())) {
            case RESOLVE -> MessageReportStatus.RESOLVED;
            case REJECT -> MessageReportStatus.REJECTED;
            default -> throw new InvalidRequestException("Thao tác phải là RESOLVE hoặc REJECT");
        });
        report.setSystemHandledBy(userRepository.getReferenceById(UUID.fromString(principal.getUid())));
        report.setSystemNote(trimToNull(request.getNote()));
        report.setSystemHandledAt(LocalDateTime.now(ZoneOffset.UTC));
        return toResponse(messageReportRepository.save(report));
    }

    /** Copies the answer and the question it answered, so the report still reads if the chat is deleted. */
    private void attachMessage(MessageReport report, User reporter, UUID messageId) {
        Message message = messageRepository.findById(messageId)
                .orElseThrow(() -> new ResourceNotFoundException("Không tìm thấy tin nhắn cần báo lỗi"));
        ChatSession session = message.getChatSession();
        if (!reporter.getUid().equals(session.getUser().getUid())) {
            throw new AccessDeniedException("Bạn chỉ có thể báo lỗi tin nhắn trong cuộc trò chuyện của mình.");
        }
        if (!Boolean.TRUE.equals(message.getIsFromAi())) {
            throw new InvalidRequestException("Chỉ có thể báo lỗi câu trả lời của nhân vật.");
        }
        // A closed report does not block a new one: the fix may not have worked
        if (messageReportRepository.existsByReporter_UidAndMessage_MessageIdAndStatusIn(reporter.getUid(), messageId, OPEN)) {
            throw new DataConflictException(STILL_OPEN);
        }

        report.setMessage(message);
        report.setSessionId(session.getSessionId());
        report.setCharacterName(session.getCharacter() != null ? session.getCharacter().getName() : null);
        report.setReportedContent(message.getContent());
        report.setUserQuestion(questionBefore(session.getSessionId(), message));
    }

    private String questionBefore(UUID sessionId, Message answer) {
        List<Message> messages = messageRepository.findByChatSessionSessionIdOrderByTimestampAsc(sessionId, true);
        String question = null;
        for (Message m : messages) {
            if (m.getMessageId().equals(answer.getMessageId())) {
                break;
            }
            if (!Boolean.TRUE.equals(m.getIsFromAi())) {
                question = m.getContent();
            }
        }
        return question;
    }

    /** The JWT filter stores its own principal type, so @AuthenticationPrincipal UserPrincipal arrives null. */
    private UserPrincipal resolvePrincipal(UserPrincipal principal) {
        if (principal != null) {
            return principal;
        }
        String userId = SecurityUtils.getUserId();
        if (userId == null) {
            throw new UnauthorizedException("Vui lòng đăng nhập để thực hiện thao tác");
        }
        User user = userRepository.findById(UUID.fromString(userId))
                .orElseThrow(() -> new UnauthorizedException("Không tìm thấy thông tin tài khoản người dùng"));
        return new UserPrincipal(user);
    }

    private MessageReport lockReport(UUID reportId) {
        return messageReportRepository.findByIdForUpdate(reportId)
                .orElseThrow(() -> new ResourceNotFoundException("Không tìm thấy báo lỗi"));
    }

    private UUID requireSchool(UserPrincipal principal) {
        if (principal.getSchoolId() == null) {
            throw new AccessDeniedException("Tài khoản School Admin không gắn với trường học.");
        }
        return principal.getSchoolId();
    }

    private static String normalize(String action) {
        return action == null ? "" : action.trim().toUpperCase();
    }

    private static String trimToNull(String text) {
        return text == null || text.isBlank() ? null : text.trim();
    }

    private PaginatedResponse<MessageReportResponse> toPage(Page<MessageReport> page) {
        return PaginatedResponse.<MessageReportResponse>builder()
                .content(page.getContent().stream().map(this::toResponse).toList())
                .currentPage(page.getNumber() + 1)
                .pageSize(page.getSize())
                .totalElements(page.getTotalElements())
                .totalPages(page.getTotalPages())
                .hasNext(page.hasNext())
                .hasPrevious(page.hasPrevious())
                .build();
    }

    private MessageReportResponse toResponse(MessageReport r) {
        User reporter = r.getReporter();
        return MessageReportResponse.builder()
                .id(r.getId())
                .messageId(r.getMessage() != null ? r.getMessage().getMessageId() : null)
                .sessionId(r.getSessionId())
                .characterName(r.getCharacterName())
                .userQuestion(r.getUserQuestion())
                .reportedContent(r.getReportedContent())
                .reason(r.getReason())
                .description(r.getDescription())
                .status(r.getStatus())
                .reporterId(reporter != null ? reporter.getUid() : null)
                .reporterName(reporter != null ? displayName(reporter) : null)
                .reporterEmail(reporter != null ? reporter.getEmail() : null)
                .reporterRole(r.getReporterRole())
                .schoolName(r.getSchool() != null ? r.getSchool().getName() : null)
                .schoolHandledByName(r.getSchoolHandledBy() != null ? displayName(r.getSchoolHandledBy()) : null)
                .schoolNote(r.getSchoolNote())
                .schoolHandledAt(r.getSchoolHandledAt())
                .escalatedAt(r.getEscalatedAt())
                .systemHandledByName(r.getSystemHandledBy() != null ? displayName(r.getSystemHandledBy()) : null)
                .systemNote(r.getSystemNote())
                .systemHandledAt(r.getSystemHandledAt())
                .createdAt(r.getCreatedAt())
                .build();
    }

    private static String displayName(User user) {
        return user.getFullName() != null && !user.getFullName().isBlank() ? user.getFullName() : user.getUserName();
    }
}
