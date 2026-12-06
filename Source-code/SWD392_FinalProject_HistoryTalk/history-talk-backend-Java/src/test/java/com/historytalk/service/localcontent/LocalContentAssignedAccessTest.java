package com.historytalk.service.localcontent;

import com.historytalk.dto.localcontent.UpdateLocalContentStatusRequest;
import com.historytalk.dto.localcontent.UpdateLocalContextRequest;
import com.historytalk.entity.assignment.Assignment;
import com.historytalk.entity.character.Character;
import com.historytalk.entity.classroom.Classroom;
import com.historytalk.entity.enums.AssignmentStatus;
import com.historytalk.entity.enums.AssignmentType;
import com.historytalk.entity.enums.ContentScope;
import com.historytalk.entity.enums.ContentStatus;
import com.historytalk.entity.enums.EntityType;
import com.historytalk.entity.enums.UserRole;
import com.historytalk.entity.historicalContext.HistoricalContext;
import com.historytalk.entity.school.School;
import com.historytalk.entity.user.User;
import com.historytalk.exception.InvalidRequestException;
import com.historytalk.repository.ClassLocalContentRepository;
import com.historytalk.repository.LocalCharacterRepository;
import com.historytalk.repository.LocalContextRepository;
import com.historytalk.repository.UserRepository;
import com.historytalk.repository.assignment.AssignmentRepository;
import com.historytalk.repository.classroom.ClassroomRepository;
import com.historytalk.repository.school.SchoolRepository;
import com.historytalk.security.UserPrincipal;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.test.util.ReflectionTestUtils;

import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyCollection;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.lenient;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * Narrowing or hiding content must not strand a class with an assignment its students can no longer open.
 */
@ExtendWith(MockitoExtension.class)
class LocalContentAssignedAccessTest {

    @Mock
    private LocalContextRepository localContextRepo;

    @Mock
    private LocalCharacterRepository localCharacterRepo;

    @Mock
    private UserRepository userRepository;

    @Mock
    private SchoolRepository schoolRepository;

    @Mock
    private ClassLocalContentRepository classLocalContentRepo;

    @Mock
    private ClassroomRepository classroomRepository;

    @InjectMocks
    private LocalContentServiceImpl localContentService;

    private final AssignmentRepository assignmentRepository = mock(AssignmentRepository.class);

    private School school;
    private User teacher;
    private User admin;
    private Classroom class10A1;
    private Classroom class10A2;
    private HistoricalContext context;

    @BeforeEach
    void setUp() {
        ReflectionTestUtils.setField(localContentService, "assignmentRepository", assignmentRepository);
        school = School.builder().id(UUID.randomUUID()).name("THPT A").localHistoryPolicyAccepted(true).build();
        teacher = User.builder().uid(UUID.randomUUID()).userName("teacher").role(UserRole.TEACHER).school(school).build();
        admin = User.builder().uid(UUID.randomUUID()).userName("admin").role(UserRole.SCHOOL_ADMIN).school(school).build();
        class10A1 = Classroom.builder().id(UUID.randomUUID()).className("10A1").school(school).build();
        class10A2 = Classroom.builder().id(UUID.randomUUID()).className("10A2").school(school).build();
        context = HistoricalContext.builder()
                .contextId(UUID.randomUUID())
                .name("Khởi nghĩa Hai Bà Trưng")
                .school(school)
                .createdBy(teacher)
                .contentScope(ContentScope.SCHOOL_WIDE)
                .isPublished(true)
                .contentStatus(ContentStatus.ACTIVE)
                .quizzes(new ArrayList<>())
                .build();

        lenient().when(schoolRepository.findById(school.getId())).thenReturn(Optional.of(school));
        lenient().when(userRepository.findById(teacher.getUid())).thenReturn(Optional.of(teacher));
        lenient().when(userRepository.findById(admin.getUid())).thenReturn(Optional.of(admin));
        lenient().when(localContextRepo.findByIdAndSchool(context.getContextId(), school.getId()))
                .thenReturn(Optional.of(context));
        lenient().when(localContextRepo.save(any(HistoricalContext.class))).thenAnswer(inv -> inv.getArgument(0));
        lenient().when(classroomRepository.findByIdAndSchoolIdAndDeletedAtIsNull(any(), eq(school.getId())))
                .thenAnswer(inv -> Optional.of(Classroom.builder().id(inv.getArgument(0)).school(school).build()));
    }

    private void assigned(AssignmentType type, UUID targetId, Classroom classroom) {
        Assignment assignment = Assignment.builder()
                .classroom(classroom)
                .title("Đọc bối cảnh")
                .assignmentType(type)
                .targetId(targetId)
                .status(AssignmentStatus.ACTIVE)
                .build();
        when(assignmentRepository.findByAssignmentTypeInAndTargetIdInAndStatusNotAndDeletedAtIsNull(
                anyCollection(), anyCollection(), eq(AssignmentStatus.CANCELLED)))
                .thenReturn(List.of(assignment));
    }

    private UpdateLocalContextRequest shareOnlyWith(Classroom classroom) {
        when(classLocalContentRepo.findClassIdsByEntityIdAndEntityType(context.getContextId(), EntityType.CONTEXT))
                .thenReturn(List.of(classroom.getId()));
        return UpdateLocalContextRequest.builder()
                .contentScope(ContentScope.CLASS_ONLY)
                .classIds(List.of(classroom.getId().toString()))
                .build();
    }

    @Test
    void narrowingToClassesThatLeaveOutAnAssignedClassIsRefused() {
        assigned(AssignmentType.CONTEXT_READING, context.getContextId(), class10A2);

        assertThatThrownBy(() -> localContentService.updateLocalContext(
                context.getContextId().toString(), shareOnlyWith(class10A1), new UserPrincipal(teacher)))
                .isInstanceOf(InvalidRequestException.class)
                .hasMessageContaining("10A2");
        verify(localContextRepo, never()).save(any());
    }

    @Test
    void narrowingThatKeepsTheAssignedClassIsAllowed() {
        assigned(AssignmentType.CONTEXT_READING, context.getContextId(), class10A1);

        localContentService.updateLocalContext(
                context.getContextId().toString(), shareOnlyWith(class10A1), new UserPrincipal(teacher));

        assertThat(context.getContentScope()).isEqualTo(ContentScope.CLASS_ONLY);
    }

    @Test
    void narrowingAContextWhoseQuizIsAssignedIsRefused() {
        com.historytalk.entity.quiz.Quiz quiz = com.historytalk.entity.quiz.Quiz.builder()
                .quizId(UUID.randomUUID()).title("Kiểm tra 15 phút").build();
        context.getQuizzes().add(quiz);
        assigned(AssignmentType.QUIZ_TEST, quiz.getQuizId(), class10A2);

        assertThatThrownBy(() -> localContentService.updateLocalContext(
                context.getContextId().toString(), shareOnlyWith(class10A1), new UserPrincipal(teacher)))
                .isInstanceOf(InvalidRequestException.class);
    }

    @Test
    void schoolAdminCannotHideAContextThatIsAssigned() {
        assigned(AssignmentType.BATTLE_MAP_MEMORY, context.getContextId(), class10A1);

        assertThatThrownBy(() -> localContentService.approveLocalContext(
                context.getContextId().toString(),
                UpdateLocalContentStatusRequest.builder().status(ContentStatus.INACTIVE).build(),
                new UserPrincipal(admin)))
                .isInstanceOf(InvalidRequestException.class)
                .hasMessageContaining("hủy bài tập");
        verify(localContextRepo, never()).save(any());
    }

    @Test
    void hidingAContextWithoutAssignmentsIsAllowed() {
        when(assignmentRepository.findByAssignmentTypeInAndTargetIdInAndStatusNotAndDeletedAtIsNull(
                anyCollection(), anyCollection(), eq(AssignmentStatus.CANCELLED)))
                .thenReturn(List.of());

        localContentService.approveLocalContext(
                context.getContextId().toString(),
                UpdateLocalContentStatusRequest.builder().status(ContentStatus.INACTIVE).build(),
                new UserPrincipal(admin));

        assertThat(context.getIsPublished()).isFalse();
    }

    @Test
    void schoolAdminCannotHideACharacterAssignedForRoleplay() {
        Character character = Character.builder()
                .characterId(UUID.randomUUID())
                .name("Trưng Trắc")
                .school(school)
                .createdBy(teacher)
                .contentScope(ContentScope.SCHOOL_WIDE)
                .isPublished(true)
                .contentStatus(ContentStatus.ACTIVE)
                .historicalContexts(new java.util.HashSet<>())
                .build();
        when(localCharacterRepo.findByIdAndSchool(character.getCharacterId(), school.getId()))
                .thenReturn(Optional.of(character));
        assigned(AssignmentType.AI_CHAT_ROLEPLAY, character.getCharacterId(), class10A1);

        assertThatThrownBy(() -> localContentService.approveLocalCharacter(
                character.getCharacterId().toString(),
                UpdateLocalContentStatusRequest.builder().status(ContentStatus.INACTIVE).build(),
                new UserPrincipal(admin)))
                .isInstanceOf(InvalidRequestException.class);
        verify(localCharacterRepo, never()).save(any());
    }

    @Test
    void switchingToSchoolWideClearsTheOldClassRows() {
        localContentService.updateLocalContext(
                context.getContextId().toString(),
                UpdateLocalContextRequest.builder().contentScope(ContentScope.SCHOOL_WIDE).classIds(List.of()).build(),
                new UserPrincipal(teacher));

        verify(classLocalContentRepo).deleteByEntityIdAndEntityType(context.getContextId(), EntityType.CONTEXT);
    }
}
