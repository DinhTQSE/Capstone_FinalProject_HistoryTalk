package com.historytalk.service.localcontent;

import com.historytalk.entity.character.Character;
import com.historytalk.entity.document.DocumentMediaMetadata;
import com.historytalk.entity.enums.EntityType;
import com.historytalk.entity.enums.MediaType;
import com.historytalk.entity.enums.UserRole;
import com.historytalk.entity.historicalContext.HistoricalContext;
import com.historytalk.entity.school.School;
import com.historytalk.entity.user.User;
import com.historytalk.exception.ForbiddenException;
import com.historytalk.repository.ClassLocalContentRepository;
import com.historytalk.repository.DocumentMediaMetadataRepository;
import com.historytalk.repository.LocalCharacterRepository;
import com.historytalk.repository.LocalContextRepository;
import com.historytalk.security.UserPrincipal;
import com.historytalk.repository.UserRepository;
import com.historytalk.repository.school.SchoolRepository;
import com.historytalk.service.historicalContext.ContextCascadeRestorer;
import com.historytalk.service.historicalContext.ContextCascadeSoftDeleter;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.data.domain.PageImpl;
import org.springframework.data.domain.Pageable;

import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

/** School trash: a teacher only sees, restores and purges content they authored. */
@ExtendWith(MockitoExtension.class)
class LocalContentTrashTest {

    @Mock
    private LocalContextRepository localContextRepo;

    @Mock
    private LocalCharacterRepository localCharacterRepo;

    @Mock
    private ClassLocalContentRepository classLocalContentRepo;

    @Mock
    private DocumentMediaMetadataRepository mediaMetadataRepository;

    @Mock
    private SchoolRepository schoolRepository;

    @Mock
    private UserRepository userRepository;

    @Mock
    private ContextCascadeSoftDeleter contextCascadeSoftDeleter;

    @Mock
    private ContextCascadeRestorer contextCascadeRestorer;

    @InjectMocks
    private LocalContentServiceImpl localContentService;

    private School school;
    private User author;
    private UserPrincipal authorPrincipal;
    private UserPrincipal otherTeacherPrincipal;
    private HistoricalContext trashedContext;

    @BeforeEach
    void setUp() {
        school = School.builder().id(UUID.randomUUID()).name("THPT A").build();
        author = User.builder().uid(UUID.randomUUID()).userName("author").role(UserRole.TEACHER).school(school).build();
        User otherTeacher = User.builder().uid(UUID.randomUUID()).userName("other").role(UserRole.TEACHER).school(school).build();
        authorPrincipal = new UserPrincipal(author);
        otherTeacherPrincipal = new UserPrincipal(otherTeacher);
        trashedContext = HistoricalContext.builder()
                .contextId(UUID.randomUUID())
                .name("Khoi nghia Hai Ba Trung")
                .school(school)
                .createdBy(author)
                .deletedAt(LocalDateTime.now(ZoneOffset.UTC))
                .build();
    }

    @Test
    void trashList_isScopedToCurrentTeacher() {
        when(localContextRepo.findTrashBySchoolAndCreator(eq(school.getId()), eq(author.getUid()), any(Pageable.class)))
                .thenReturn(new PageImpl<>(List.of(trashedContext)));

        var res = localContentService.getTrashedContexts(1, 10, authorPrincipal);

        assertThat(res.getContent()).hasSize(1);
        verify(localContextRepo, never()).findTrashBySchool(any(), any());
    }

    @Test
    void otherTeacher_cannotRestoreContext() {
        when(localContextRepo.findTrashedByIdAndSchool(trashedContext.getContextId(), school.getId()))
                .thenReturn(Optional.of(trashedContext));

        assertThatThrownBy(() -> localContentService.restoreLocalContext(
                trashedContext.getContextId().toString(), otherTeacherPrincipal))
                .isInstanceOf(ForbiddenException.class);
        assertThat(trashedContext.getDeletedAt()).isNotNull();
    }

    @Test
    void otherTeacher_cannotPermanentlyDeleteContext() {
        when(localContextRepo.findTrashedByIdAndSchool(trashedContext.getContextId(), school.getId()))
                .thenReturn(Optional.of(trashedContext));

        assertThatThrownBy(() -> localContentService.permanentDeleteLocalContext(
                trashedContext.getContextId().toString(), otherTeacherPrincipal))
                .isInstanceOf(ForbiddenException.class);
        verify(localContextRepo, never()).delete(any(HistoricalContext.class));
    }

    @Test
    void permanentDelete_removesClassAssignmentsAndMediaRows() {
        DocumentMediaMetadata video = DocumentMediaMetadata.builder()
                .entityType(EntityType.CONTEXT)
                .entityId(trashedContext.getContextId())
                .mediaType(MediaType.VIDEO)
                .storagePath("CONTEXT/x/intro.mp4")
                .build();
        when(localContextRepo.findTrashedByIdAndSchool(trashedContext.getContextId(), school.getId()))
                .thenReturn(Optional.of(trashedContext));
        when(mediaMetadataRepository.findAllByEntityTypeAndEntityId(EntityType.CONTEXT, trashedContext.getContextId()))
                .thenReturn(List.of(video));

        localContentService.permanentDeleteLocalContext(trashedContext.getContextId().toString(), authorPrincipal);

        verify(classLocalContentRepo).deleteByEntityIdAndEntityType(trashedContext.getContextId(), EntityType.CONTEXT);
        verify(mediaMetadataRepository).delete(video);
        verify(localContextRepo).delete(trashedContext);
    }

    @Test
    void otherTeacher_cannotRestoreCharacter() {
        Character trashedCharacter = Character.builder()
                .characterId(UUID.randomUUID())
                .name("Hai Ba Trung")
                .school(school)
                .createdBy(author)
                .deletedAt(LocalDateTime.now(ZoneOffset.UTC))
                .build();
        when(localCharacterRepo.findTrashedByIdAndSchool(trashedCharacter.getCharacterId(), school.getId()))
                .thenReturn(Optional.of(trashedCharacter));

        assertThatThrownBy(() -> localContentService.restoreLocalCharacter(
                trashedCharacter.getCharacterId().toString(), otherTeacherPrincipal))
                .isInstanceOf(ForbiddenException.class);
    }

    // ── Cascade like global contexts (BUS-SPEC §2.9) ───────────────────────────

    @Test
    void deleteLocalContext_cascadesChildrenWithContextMicrosecondTimestamp() {
        HistoricalContext liveContext = HistoricalContext.builder()
                .contextId(UUID.randomUUID())
                .name("Chien thang Bach Dang")
                .school(school)
                .createdBy(author)
                .build();
        when(schoolRepository.findById(school.getId())).thenReturn(Optional.of(school));
        when(userRepository.findById(author.getUid())).thenReturn(Optional.of(author));
        when(localContextRepo.findByIdAndSchool(liveContext.getContextId(), school.getId()))
                .thenReturn(Optional.of(liveContext));

        localContentService.deleteLocalContext(liveContext.getContextId().toString(), authorPrincipal);

        assertThat(liveContext.getDeletedAt()).isNotNull();
        assertThat(liveContext.getDeletedAt().getNano() % 1_000).isZero();
        verify(contextCascadeSoftDeleter).softDeleteChildren(liveContext, liveContext.getDeletedAt());
    }

    @Test
    void restoreLocalContext_restoresChildrenWithTheTrashedTimestamp() {
        LocalDateTime trashedAt = LocalDateTime.of(2026, 11, 30, 8, 0, 0, 123_456_000);
        trashedContext.setDeletedAt(trashedAt);
        when(localContextRepo.findTrashedByIdAndSchool(trashedContext.getContextId(), school.getId()))
                .thenReturn(Optional.of(trashedContext));
        when(localContextRepo.save(any(HistoricalContext.class))).thenAnswer(inv -> inv.getArgument(0));

        localContentService.restoreLocalContext(trashedContext.getContextId().toString(), authorPrincipal);

        assertThat(trashedContext.getDeletedAt()).isNull();
        verify(contextCascadeRestorer).restoreChildren(trashedContext.getContextId(), trashedAt);
    }

    @Test
    void restoreLocalContext_otherTeacher_restoresNothing() {
        when(localContextRepo.findTrashedByIdAndSchool(trashedContext.getContextId(), school.getId()))
                .thenReturn(Optional.of(trashedContext));

        assertThatThrownBy(() -> localContentService.restoreLocalContext(
                trashedContext.getContextId().toString(), otherTeacherPrincipal))
                .isInstanceOf(ForbiddenException.class);
        verifyNoInteractions(contextCascadeRestorer);
    }

    @Test
    void deleteLocalContext_quizInActiveAssignment_refusesAndDeletesNothing() {
        com.historytalk.repository.assignment.AssignmentRepository assignmentRepository =
                org.mockito.Mockito.mock(com.historytalk.repository.assignment.AssignmentRepository.class);
        org.springframework.test.util.ReflectionTestUtils.setField(
                localContentService, "assignmentRepository", assignmentRepository);
        com.historytalk.entity.quiz.Quiz assignedQuiz = com.historytalk.entity.quiz.Quiz.builder()
                .quizId(UUID.randomUUID()).title("Kiem tra 15 phut").build();
        HistoricalContext liveContext = HistoricalContext.builder()
                .contextId(UUID.randomUUID())
                .name("Chien thang Bach Dang")
                .school(school)
                .createdBy(author)
                .quizzes(new java.util.ArrayList<>(List.of(assignedQuiz)))
                .build();
        when(schoolRepository.findById(school.getId())).thenReturn(Optional.of(school));
        when(userRepository.findById(author.getUid())).thenReturn(Optional.of(author));
        when(localContextRepo.findByIdAndSchool(liveContext.getContextId(), school.getId()))
                .thenReturn(Optional.of(liveContext));
        org.mockito.Mockito.lenient().when(assignmentRepository.existsByAssignmentTypeAndTargetIdAndStatusNotAndDeletedAtIsNull(
                com.historytalk.entity.enums.AssignmentType.QUIZ_TEST, assignedQuiz.getQuizId(),
                com.historytalk.entity.enums.AssignmentStatus.CANCELLED)).thenReturn(true);

        assertThatThrownBy(() -> localContentService.deleteLocalContext(
                liveContext.getContextId().toString(), authorPrincipal))
                .isInstanceOf(com.historytalk.exception.InvalidRequestException.class)
                .hasMessage("Không thể xóa bối cảnh vì có bộ đề đang được giao cho học sinh. Vui lòng hủy bài tập trước.");
        assertThat(liveContext.getDeletedAt()).isNull();
        verifyNoInteractions(contextCascadeSoftDeleter);
    }
}
