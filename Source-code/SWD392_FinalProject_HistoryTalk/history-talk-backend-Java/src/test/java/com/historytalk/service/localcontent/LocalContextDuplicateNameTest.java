package com.historytalk.service.localcontent;

import com.historytalk.dto.localcontent.CreateLocalContextRequest;
import com.historytalk.dto.localcontent.UpdateLocalContentStatusRequest;
import com.historytalk.dto.localcontent.UpdateLocalContextRequest;
import com.historytalk.entity.classroom.Classroom;
import com.historytalk.entity.enums.ContentScope;
import com.historytalk.entity.enums.ContentStatus;
import com.historytalk.entity.enums.EntityType;
import com.historytalk.entity.enums.UserRole;
import com.historytalk.entity.historicalContext.HistoricalContext;
import com.historytalk.entity.localcontent.ClassLocalContent;
import com.historytalk.entity.school.School;
import com.historytalk.entity.user.User;
import com.historytalk.exception.DataConflictException;
import com.historytalk.repository.ClassLocalContentRepository;
import com.historytalk.repository.DocumentRepository;
import com.historytalk.repository.LocalContextRepository;
import com.historytalk.repository.UserRepository;
import com.historytalk.repository.classroom.ClassroomRepository;
import com.historytalk.repository.school.SchoolRepository;
import com.historytalk.security.UserPrincipal;
import com.historytalk.service.historicalContext.ContextCascadeRestorer;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.mockito.junit.jupiter.MockitoSettings;
import org.mockito.quality.Strictness;

import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.Collection;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/** One teacher: no duplicate name within a class, nor among their school-wide contexts. */
@ExtendWith(MockitoExtension.class)
@MockitoSettings(strictness = Strictness.LENIENT)
class LocalContextDuplicateNameTest {

    private static final String NAME = "Trận Bạch Đằng (938)";

    @Mock private LocalContextRepository localContextRepo;
    @Mock private UserRepository userRepository;
    @Mock private SchoolRepository schoolRepository;
    @Mock private DocumentRepository documentRepository;
    @Mock private ClassLocalContentRepository classLocalContentRepo;
    @Mock private ClassroomRepository classroomRepository;
    @Mock private ContextCascadeRestorer contextCascadeRestorer;
    @InjectMocks private LocalContentServiceImpl service;

    private final UUID classA = UUID.randomUUID();
    private final UUID classB = UUID.randomUUID();
    private final List<HistoricalContext> live = new ArrayList<>();
    private final List<ClassLocalContent> links = new ArrayList<>();
    private School school;
    private User teacher;
    private UserPrincipal principal;

    @BeforeEach
    void setUp() {
        school = School.builder().id(UUID.randomUUID()).name("THPT A").localHistoryPolicyAccepted(true).build();
        teacher = user();
        principal = new UserPrincipal(teacher);
        when(schoolRepository.findById(school.getId())).thenReturn(Optional.of(school));
        when(userRepository.findById(teacher.getUid())).thenReturn(Optional.of(teacher));
        when(classroomRepository.findByIdAndSchoolIdAndDeletedAtIsNull(any(), eq(school.getId())))
                .thenReturn(Optional.of(Classroom.builder().className("10A1").build()));
        when(localContextRepo.save(any())).thenAnswer(inv -> {
            HistoricalContext c = inv.getArgument(0);
            if (c.getContextId() == null) c.setContextId(UUID.randomUUID());
            return c;
        });
        when(localContextRepo.findLiveByCreatorAndScope(any(), any(), any())).thenAnswer(inv -> live.stream()
                .filter(c -> c.getCreatedBy().getUid().equals(inv.getArgument(1)) && c.getContentScope() == inv.getArgument(2))
                .toList());
        when(classLocalContentRepo.findByEntityIdInAndEntityType(any(), eq(EntityType.CONTEXT))).thenAnswer(inv ->
                links.stream().filter(l -> ((Collection<?>) inv.getArgument(0)).contains(l.getEntityId())).toList());
        when(classLocalContentRepo.findClassIdsByEntityIdAndEntityType(any(), eq(EntityType.CONTEXT))).thenAnswer(inv ->
                links.stream().filter(l -> l.getEntityId().equals(inv.getArgument(0))).map(ClassLocalContent::getClassId).toList());
    }

    private User user() {
        return User.builder().uid(UUID.randomUUID()).userName("t").role(UserRole.TEACHER).school(school).build();
    }

    private HistoricalContext existing(User author, String name, ContentScope scope, boolean published, UUID... classes) {
        HistoricalContext c = HistoricalContext.builder().contextId(UUID.randomUUID()).name(name).description("Mô tả sự kiện")
                .school(school).createdBy(author).contentScope(scope).isPublished(published)
                .contentStatus(published ? ContentStatus.ACTIVE : ContentStatus.DRAFT).build();
        live.add(c);
        for (UUID id : classes) {
            links.add(ClassLocalContent.builder().entityId(c.getContextId()).entityType(EntityType.CONTEXT).classId(id).build());
        }
        when(localContextRepo.findByIdAndSchool(c.getContextId(), school.getId())).thenReturn(Optional.of(c));
        return c;
    }

    private void create(String name, ContentScope scope, UUID... classes) {
        service.createLocalContext(CreateLocalContextRequest.builder().name(name).description("Mô tả sự kiện")
                .contentScope(scope).classIds(java.util.Arrays.stream(classes).map(UUID::toString).toList()).build(), principal);
    }

    private void update(HistoricalContext c, UpdateLocalContextRequest req) {
        service.updateLocalContext(c.getContextId().toString(), req, principal);
    }

    @Test
    void create_sameClass_isRefused_evenAgainstADraftOrAnotherSpelling() {
        existing(teacher, NAME, ContentScope.CLASS_ONLY, false, classA);

        assertThatThrownBy(() -> create("  trận  BẠCH đằng (938) ", ContentScope.CLASS_ONLY, classA, classB))
                .isInstanceOf(DataConflictException.class).hasMessageContaining("10A1");
        assertThatThrownBy(() -> create(java.text.Normalizer.normalize(NAME, java.text.Normalizer.Form.NFD), ContentScope.CLASS_ONLY, classA))
                .isInstanceOf(DataConflictException.class);
        verify(localContextRepo, never()).save(any());
    }

    @Test
    void create_otherClassOrOtherTeacher_isAllowed() {
        existing(teacher, NAME, ContentScope.CLASS_ONLY, true, classA);
        existing(user(), NAME, ContentScope.SCHOOL_WIDE, true);

        assertThatCode(() -> create(NAME, ContentScope.CLASS_ONLY, classB)).doesNotThrowAnyException();
        assertThatCode(() -> create(NAME, ContentScope.SCHOOL_WIDE)).doesNotThrowAnyException();
    }

    @Test
    void schoolWideAndClassOnly_mayShareAName_butCannotMoveOntoEachOther() {
        create(NAME, ContentScope.SCHOOL_WIDE);
        create(NAME, ContentScope.CLASS_ONLY, classA);
        HistoricalContext wide = existing(teacher, NAME, ContentScope.SCHOOL_WIDE, true);
        assertThatCode(() -> create(NAME, ContentScope.CLASS_ONLY, classA)).doesNotThrowAnyException();
        HistoricalContext inClass = existing(teacher, NAME, ContentScope.CLASS_ONLY, true, classA);

        assertThatThrownBy(() -> update(inClass, UpdateLocalContextRequest.builder().contentScope(ContentScope.SCHOOL_WIDE).build()))
                .isInstanceOf(DataConflictException.class).hasMessageContaining("toàn trường");
        assertThatThrownBy(() -> update(wide, UpdateLocalContextRequest.builder().contentScope(ContentScope.CLASS_ONLY)
                .classIds(List.of(classA.toString())).build()))
                .isInstanceOf(DataConflictException.class).hasMessageContaining("10A1");
        assertThatCode(() -> update(wide, UpdateLocalContextRequest.builder().contentScope(ContentScope.CLASS_ONLY)
                .classIds(List.of(classB.toString())).build())).doesNotThrowAnyException();
    }

    @Test
    void create_secondSchoolWideOfSameTeacher_isRefused() {
        existing(teacher, NAME, ContentScope.SCHOOL_WIDE, true);

        assertThatThrownBy(() -> create(NAME, ContentScope.SCHOOL_WIDE))
                .isInstanceOf(DataConflictException.class).hasMessageContaining("toàn trường");
    }

    @Test
    void update_intoADuplicate_isRefused() {
        existing(teacher, NAME, ContentScope.CLASS_ONLY, true, classA);
        existing(teacher, NAME, ContentScope.SCHOOL_WIDE, true);
        HistoricalContext renamed = existing(teacher, "Tên khác", ContentScope.CLASS_ONLY, true, classA);
        HistoricalContext moved = existing(teacher, NAME, ContentScope.CLASS_ONLY, true, classB);

        assertThatThrownBy(() -> update(renamed, UpdateLocalContextRequest.builder().name(NAME).build()))
                .isInstanceOf(DataConflictException.class);
        assertThatThrownBy(() -> update(moved, UpdateLocalContextRequest.builder()
                .classIds(List.of(classA.toString(), classB.toString())).build())).isInstanceOf(DataConflictException.class);
        assertThatThrownBy(() -> update(moved, UpdateLocalContextRequest.builder().contentScope(ContentScope.SCHOOL_WIDE).build()))
                .isInstanceOf(DataConflictException.class);
    }

    @Test
    void olderDuplicate_staysEditable_butCannotBePublishedBesideThePublishedOne() {
        existing(teacher, NAME, ContentScope.CLASS_ONLY, true, classA);
        HistoricalContext draft = existing(teacher, NAME, ContentScope.CLASS_ONLY, false, classA);

        assertThatCode(() -> update(draft, UpdateLocalContextRequest.builder().name(NAME).description("Mô tả mới hơn")
                .contentScope(ContentScope.CLASS_ONLY).classIds(List.of(classA.toString())).build())).doesNotThrowAnyException();
        assertThatThrownBy(() -> update(draft, UpdateLocalContextRequest.builder().isPublished(true).build()))
                .isInstanceOf(DataConflictException.class);
        assertThatThrownBy(() -> service.submitLocalContext(draft.getContextId().toString(), principal))
                .isInstanceOf(DataConflictException.class);
        UpdateLocalContentStatusRequest active = new UpdateLocalContentStatusRequest();
        active.setStatus(ContentStatus.ACTIVE);
        assertThatThrownBy(() -> service.updateLocalContextStatus(draft.getContextId().toString(), active, principal))
                .isInstanceOf(DataConflictException.class);
    }

    @Test
    void restore_isRefusedWhileTheNameIsTaken() {
        existing(teacher, NAME, ContentScope.CLASS_ONLY, true, classA);
        HistoricalContext trashed = existing(teacher, NAME, ContentScope.CLASS_ONLY, true, classA);
        live.remove(trashed);
        trashed.setDeletedAt(LocalDateTime.now());
        when(localContextRepo.findTrashedByIdAndSchool(trashed.getContextId(), school.getId())).thenReturn(Optional.of(trashed));

        assertThatThrownBy(() -> service.restoreLocalContext(trashed.getContextId().toString(), principal))
                .isInstanceOf(DataConflictException.class);
        live.clear();
        assertThatCode(() -> service.restoreLocalContext(trashed.getContextId().toString(), principal)).doesNotThrowAnyException();
    }
}
