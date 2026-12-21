package com.historytalk.service.report;

import com.historytalk.dto.report.CreateMessageReportRequest;
import com.historytalk.dto.report.MessageReportResponse;
import com.historytalk.dto.report.ReviewMessageReportRequest;
import com.historytalk.entity.character.Character;
import com.historytalk.entity.chat.ChatSession;
import com.historytalk.entity.chat.Message;
import com.historytalk.entity.enums.MessageReportReason;
import com.historytalk.entity.enums.MessageReportStatus;
import com.historytalk.entity.enums.UserRole;
import com.historytalk.entity.report.MessageReport;
import com.historytalk.entity.school.School;
import com.historytalk.entity.user.User;
import com.historytalk.exception.DataConflictException;
import com.historytalk.exception.InvalidRequestException;
import com.historytalk.repository.MessageRepository;
import com.historytalk.repository.UserRepository;
import com.historytalk.repository.report.MessageReportRepository;
import com.historytalk.security.UserPrincipal;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.security.access.AccessDeniedException;

import java.time.LocalDateTime;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.argThat;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.*;

@ExtendWith(MockitoExtension.class)
class MessageReportServiceImplTest {

    @Mock
    private MessageReportRepository messageReportRepository;

    @Mock
    private MessageRepository messageRepository;

    @Mock
    private UserRepository userRepository;

    @InjectMocks
    private MessageReportServiceImpl service;

    private final School school = School.builder().id(UUID.randomUUID()).name("THPT Demo").build();

    private User user(UserRole role, School school) {
        User user = new User();
        user.setUid(UUID.randomUUID());
        user.setUserName(role.name().toLowerCase());
        user.setEmail(role.name().toLowerCase() + "@historytalk.com");
        user.setRole(role);
        user.setSchool(school);
        lenient().when(userRepository.findById(user.getUid())).thenReturn(Optional.of(user));
        return user;
    }

    private Message answerIn(User owner) {
        Character character = new Character();
        character.setName("Ngô Quyền");
        ChatSession session = new ChatSession();
        session.setSessionId(UUID.randomUUID());
        session.setUser(owner);
        session.setCharacter(character);
        Message question = new Message();
        question.setMessageId(UUID.randomUUID());
        question.setIsFromAi(false);
        question.setContent("Ngài sinh năm nào?");
        Message answer = new Message();
        answer.setMessageId(UUID.randomUUID());
        answer.setIsFromAi(true);
        answer.setContent("Ta sinh năm 1000.");
        answer.setChatSession(session);
        lenient().when(messageRepository.findById(answer.getMessageId())).thenReturn(Optional.of(answer));
        lenient().when(messageRepository.findByChatSessionSessionIdOrderByTimestampAsc(session.getSessionId(), true))
                .thenReturn(List.of(question, answer));
        return answer;
    }

    private CreateMessageReportRequest reportOf(Message answer) {
        return CreateMessageReportRequest.builder()
                .messageId(answer.getMessageId()).reason(MessageReportReason.WRONG_FACT).description("Sai năm sinh").build();
    }

    @Test
    void aStudentsReportGoesToTheSchoolAdminWithTheAnswerAndQuestionCopied() {
        User student = user(UserRole.SCHOOL_STUDENT, school);
        Message answer = answerIn(student);
        when(messageReportRepository.saveAndFlush(any())).thenAnswer(i -> i.getArgument(0));

        MessageReportResponse report = service.createReport(new UserPrincipal(student), reportOf(answer));

        assertEquals(MessageReportStatus.PENDING_SCHOOL, report.getStatus());
        assertEquals("THPT Demo", report.getSchoolName());
        assertEquals("Ngô Quyền", report.getCharacterName());
        assertEquals("Ngài sinh năm nào?", report.getUserQuestion());
        assertEquals("Ta sinh năm 1000.", report.getReportedContent());
    }

    @Test
    void aCustomersReportGoesStraightToTheSystemAdmin() {
        User customer = user(UserRole.CUSTOMER, null);
        Message answer = answerIn(customer);
        when(messageReportRepository.saveAndFlush(any())).thenAnswer(i -> i.getArgument(0));

        MessageReportResponse report = service.createReport(new UserPrincipal(customer), reportOf(answer));

        assertEquals(MessageReportStatus.PENDING_SYSTEM, report.getStatus());
        assertNull(report.getSchoolName());
    }

    @Test
    void theReporterIsTakenFromTheSecurityContextWhenNoUserPrincipalIsInjected() {
        // The JWT filter stores its own principal type, so the controller receives a null UserPrincipal
        User customer = user(UserRole.CUSTOMER, null);
        Message answer = answerIn(customer);
        when(messageReportRepository.saveAndFlush(any())).thenAnswer(i -> i.getArgument(0));
        org.springframework.security.core.context.SecurityContextHolder.getContext().setAuthentication(
                new org.springframework.security.authentication.UsernamePasswordAuthenticationToken(
                        customer.getUid().toString(), null, List.of()));
        try {
            MessageReportResponse report = service.createReport(null, reportOf(answer));

            assertEquals(MessageReportStatus.PENDING_SYSTEM, report.getStatus());
            assertEquals(customer.getUid(), report.getReporterId());
        } finally {
            org.springframework.security.core.context.SecurityContextHolder.clearContext();
        }
    }

    @Test
    void anAnswerCannotBeReportedAgainWhileTheEarlierReportIsOpen() {
        User student = user(UserRole.SCHOOL_STUDENT, school);
        Message answer = answerIn(student);
        when(messageReportRepository.existsByReporter_UidAndMessage_MessageIdAndStatusIn(
                eq(student.getUid()), eq(answer.getMessageId()), any())).thenReturn(true);

        assertThrows(DataConflictException.class, () -> service.createReport(new UserPrincipal(student), reportOf(answer)));
        verify(messageReportRepository, never()).saveAndFlush(any());
    }

    @Test
    void anAnswerCanBeReportedAgainOnceTheEarlierReportIsClosed() {
        User student = user(UserRole.SCHOOL_STUDENT, school);
        Message answer = answerIn(student);
        when(messageReportRepository.existsByReporter_UidAndMessage_MessageIdAndStatusIn(
                eq(student.getUid()), eq(answer.getMessageId()),
                argThat(statuses -> statuses.contains(MessageReportStatus.PENDING_SCHOOL)
                        && statuses.contains(MessageReportStatus.PENDING_SYSTEM)
                        && !statuses.contains(MessageReportStatus.RESOLVED)
                        && !statuses.contains(MessageReportStatus.REJECTED)))).thenReturn(false);
        when(messageReportRepository.saveAndFlush(any())).thenAnswer(i -> i.getArgument(0));

        MessageReportResponse report = service.createReport(new UserPrincipal(student), reportOf(answer));

        assertEquals(MessageReportStatus.PENDING_SCHOOL, report.getStatus());
    }

    @Test
    void nobodyCanReportAnAnswerFromSomeoneElsesChat() {
        User student = user(UserRole.SCHOOL_STUDENT, school);
        User other = new User();
        other.setUid(UUID.randomUUID());
        Message answer = answerIn(other);

        assertThrows(AccessDeniedException.class, () -> service.createReport(new UserPrincipal(student), reportOf(answer)));
        verify(messageReportRepository, never()).saveAndFlush(any());
    }

    @Test
    void aSchoolAdminCanEscalateAReportToTheSystemAdmin() {
        User admin = user(UserRole.SCHOOL_ADMIN, school);
        MessageReport report = MessageReport.builder().id(UUID.randomUUID()).school(school)
                .reason(MessageReportReason.WRONG_FACT).status(MessageReportStatus.PENDING_SCHOOL).build();
        when(messageReportRepository.findByIdForUpdate(report.getId())).thenReturn(Optional.of(report));
        when(messageReportRepository.save(any())).thenAnswer(i -> i.getArgument(0));

        MessageReportResponse handled = service.reviewAsSchoolAdmin(new UserPrincipal(admin), report.getId(),
                ReviewMessageReportRequest.builder().action("escalate").note("Nhờ sửa tài liệu").build());

        assertEquals(MessageReportStatus.PENDING_SYSTEM, handled.getStatus());
        assertNotNull(handled.getEscalatedAt());
        assertEquals("Nhờ sửa tài liệu", handled.getSchoolNote());
    }

    @Test
    void aSchoolAdminCannotHandleAnotherSchoolsReport() {
        User admin = user(UserRole.SCHOOL_ADMIN, school);
        MessageReport report = MessageReport.builder().id(UUID.randomUUID())
                .school(School.builder().id(UUID.randomUUID()).build())
                .reason(MessageReportReason.OTHER).status(MessageReportStatus.PENDING_SCHOOL).build();
        when(messageReportRepository.findByIdForUpdate(report.getId())).thenReturn(Optional.of(report));

        assertThrows(AccessDeniedException.class, () -> service.reviewAsSchoolAdmin(new UserPrincipal(admin), report.getId(),
                ReviewMessageReportRequest.builder().action("RESOLVE").build()));
    }

    @Test
    void theSystemAdminCannotTakeAReportTheSchoolHasNotEscalated() {
        User systemAdmin = user(UserRole.SYSTEM_ADMIN, null);
        MessageReport report = MessageReport.builder().id(UUID.randomUUID()).school(school)
                .reason(MessageReportReason.OTHER).status(MessageReportStatus.PENDING_SCHOOL).build();
        when(messageReportRepository.findByIdForUpdate(report.getId())).thenReturn(Optional.of(report));

        assertThrows(InvalidRequestException.class, () -> service.reviewAsSystemAdmin(new UserPrincipal(systemAdmin),
                report.getId(), ReviewMessageReportRequest.builder().action("RESOLVE").build()));
    }

    @Test
    void theSystemAdminResolvesAnEscalatedReport() {
        User systemAdmin = user(UserRole.SYSTEM_ADMIN, null);
        MessageReport report = MessageReport.builder().id(UUID.randomUUID()).school(school).escalatedAt(LocalDateTime.now())
                .reason(MessageReportReason.WRONG_FACT).status(MessageReportStatus.PENDING_SYSTEM).build();
        when(messageReportRepository.findByIdForUpdate(report.getId())).thenReturn(Optional.of(report));
        when(messageReportRepository.save(any())).thenAnswer(i -> i.getArgument(0));

        MessageReportResponse handled = service.reviewAsSystemAdmin(new UserPrincipal(systemAdmin), report.getId(),
                ReviewMessageReportRequest.builder().action("RESOLVE").note("Đã sửa tài liệu").build());

        assertEquals(MessageReportStatus.RESOLVED, handled.getStatus());
        assertEquals("Đã sửa tài liệu", handled.getSystemNote());
    }
}
