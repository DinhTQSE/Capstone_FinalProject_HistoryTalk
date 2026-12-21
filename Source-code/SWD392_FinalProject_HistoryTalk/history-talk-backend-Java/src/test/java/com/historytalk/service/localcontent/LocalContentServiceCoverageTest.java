package com.historytalk.service.localcontent;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.historytalk.dto.PaginatedResponse;
import com.historytalk.dto.document.PdfExtractionResponse;
import com.historytalk.dto.historicalContext.CreateHistoricalContextDocumentRequest;
import com.historytalk.dto.historicalContext.HistoricalContextDocumentResponse;
import com.historytalk.dto.historicalContext.UpdateHistoricalContextDocumentRequest;
import com.historytalk.dto.localcontent.CreateLocalCharacterRequest;
import com.historytalk.dto.localcontent.CreateLocalContextRequest;
import com.historytalk.dto.localcontent.LocalContentResponse;
import com.historytalk.dto.localcontent.LocalStoryUsageResponse;
import com.historytalk.dto.localcontent.UpdateLocalCharacterRequest;
import com.historytalk.dto.localcontent.UpdateLocalContentStatusRequest;
import com.historytalk.dto.localcontent.UpdateLocalContextRequest;
import com.historytalk.dto.quiz.CreateQuizRequest;
import com.historytalk.dto.quiz.QuestionRequest;
import com.historytalk.dto.quiz.QuestionResponse;
import com.historytalk.dto.quiz.QuizStaffResponse;
import com.historytalk.dto.quiz.UpdateQuizRequest;
import com.historytalk.entity.character.Character;
import com.historytalk.entity.chat.ChatSession;
import com.historytalk.entity.chat.Message;
import com.historytalk.entity.classroom.Classroom;
import com.historytalk.entity.document.Document;
import com.historytalk.entity.document.DocumentMediaMetadata;
import com.historytalk.entity.enums.AssignmentStatus;
import com.historytalk.entity.enums.AssignmentType;
import com.historytalk.entity.enums.ContentScope;
import com.historytalk.entity.enums.ContentStatus;
import com.historytalk.entity.enums.DocumentType;
import com.historytalk.entity.enums.EntityType;
import com.historytalk.entity.enums.EventCategory;
import com.historytalk.entity.enums.EventEra;
import com.historytalk.entity.enums.MediaType;
import com.historytalk.entity.enums.UserRole;
import com.historytalk.entity.historicalContext.HistoricalContext;
import com.historytalk.entity.localcontent.ClassLocalContent;
import com.historytalk.entity.quiz.Quiz;
import com.historytalk.entity.school.School;
import com.historytalk.entity.user.User;
import com.historytalk.exception.ForbiddenException;
import com.historytalk.exception.InvalidRequestException;
import com.historytalk.exception.ResourceNotFoundException;
import com.historytalk.exception.UnauthorizedException;
import com.historytalk.repository.ChatSessionRepository;
import com.historytalk.repository.ClassLocalContentRepository;
import com.historytalk.repository.DocumentMediaMetadataRepository;
import com.historytalk.repository.DocumentRepository;
import com.historytalk.repository.LocalCharacterRepository;
import com.historytalk.repository.LocalContextRepository;
import com.historytalk.repository.QuestionRepository;
import com.historytalk.repository.QuizRepository;
import com.historytalk.repository.UserRepository;
import com.historytalk.repository.assignment.AssignmentRepository;
import com.historytalk.repository.classroom.ClassStudentRepository;
import com.historytalk.repository.classroom.ClassroomRepository;
import com.historytalk.repository.school.SchoolRepository;
import com.historytalk.security.UserPrincipal;
import com.historytalk.service.chat.AiServiceClient;
import com.historytalk.service.common.CascadeSoftDeleteHelper;
import com.historytalk.service.document.PdfExtractionService;
import com.historytalk.service.document.SupabaseDocumentStorageService;
import com.historytalk.service.document.UploadedDocumentFile;
import com.historytalk.service.historicalContext.ContextCascadeRestorer;
import com.historytalk.service.historicalContext.ContextCascadeSoftDeleter;
import com.historytalk.service.historicalContext.strategy.DocumentProcessorFactory;
import com.historytalk.service.historicalContext.strategy.DocumentProcessorStrategy;
import com.historytalk.service.quiz.QuizService;
import com.historytalk.service.speech.CharacterVoices;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.Spy;
import org.mockito.junit.jupiter.MockitoExtension;
import org.mockito.junit.jupiter.MockitoSettings;
import org.mockito.quality.Strictness;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageImpl;
import org.springframework.data.domain.Pageable;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.security.authentication.TestingAuthenticationToken;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.test.util.ReflectionTestUtils;

import java.io.IOException;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
@MockitoSettings(strictness = Strictness.LENIENT)
class LocalContentServiceCoverageTest {

    @Mock private LocalContextRepository localContextRepo;
    @Mock private LocalCharacterRepository localCharacterRepo;
    @Mock private UserRepository userRepository;
    @Mock private SchoolRepository schoolRepository;
    @Mock private DocumentRepository documentRepository;
    @Mock private AiServiceClient aiServiceClient;
    @Mock private ClassLocalContentRepository classLocalContentRepo;
    @Spy  private ObjectMapper objectMapper = new ObjectMapper();
    @Mock private DocumentProcessorFactory documentProcessorFactory;
    @Mock private DocumentProcessorStrategy processorStrategy;
    @Mock private QuizRepository quizRepository;
    @Mock private QuestionRepository questionRepository;
    @Mock private QuizService quizService;
    @Mock private ClassStudentRepository classStudentRepository;
    @Mock private ClassroomRepository classroomRepository;
    @Mock private DocumentMediaMetadataRepository mediaMetadataRepository;
    @Mock private ContextCascadeSoftDeleter contextCascadeSoftDeleter;
    @Mock private ContextCascadeRestorer contextCascadeRestorer;

    @Mock private AssignmentRepository assignmentRepository;
    @Mock private PdfExtractionService pdfExtractionService;
    @Mock private SupabaseDocumentStorageService supabaseDocumentStorageService;
    @Mock private ChatSessionRepository chatSessionRepository;
    @Mock private CascadeSoftDeleteHelper cascadeSoftDeleteHelper;

    @InjectMocks
    private LocalContentServiceImpl service;

    private School school;
    private User teacher;
    private User otherTeacher;
    private User admin;
    private User student;
    private UserPrincipal teacherPrincipal;
    private UserPrincipal otherTeacherPrincipal;
    private UserPrincipal adminPrincipal;
    private UserPrincipal studentPrincipal;
    private UUID classId;
    private Classroom classroom;

    @BeforeEach
    void setUp() {
        SecurityContextHolder.clearContext();
        ReflectionTestUtils.setField(service, "assignmentRepository", assignmentRepository);
        ReflectionTestUtils.setField(service, "pdfExtractionService", pdfExtractionService);
        ReflectionTestUtils.setField(service, "supabaseDocumentStorageService", supabaseDocumentStorageService);
        ReflectionTestUtils.setField(service, "chatSessionRepository", chatSessionRepository);
        ReflectionTestUtils.setField(service, "cascadeSoftDeleteHelper", cascadeSoftDeleteHelper);

        school = School.builder()
                .id(UUID.randomUUID())
                .name("THPT Nguyen Hue")
                .localHistoryPolicyAccepted(true)
                .build();
        teacher = User.builder()
                .uid(UUID.randomUUID())
                .userName("teacher1")
                .fullName("Nguyen Van A")
                .role(UserRole.TEACHER)
                .school(school)
                .build();
        otherTeacher = User.builder()
                .uid(UUID.randomUUID())
                .userName("teacher2")
                .fullName("Tran Thi B")
                .role(UserRole.TEACHER)
                .school(school)
                .build();
        admin = User.builder()
                .uid(UUID.randomUUID())
                .userName("school_admin")
                .fullName("Admin Truong")
                .role(UserRole.SCHOOL_ADMIN)
                .school(school)
                .build();
        student = User.builder()
                .uid(UUID.randomUUID())
                .userName("student1")
                .fullName("Hoc Sinh 1")
                .role(UserRole.SCHOOL_STUDENT)
                .school(school)
                .build();

        teacherPrincipal = new UserPrincipal(teacher);
        otherTeacherPrincipal = new UserPrincipal(otherTeacher);
        adminPrincipal = new UserPrincipal(admin);
        studentPrincipal = new UserPrincipal(student);

        classId = UUID.randomUUID();
        classroom = Classroom.builder()
                .id(classId)
                .className("10A1")
                .school(school)
                .build();

        when(schoolRepository.findById(school.getId())).thenReturn(Optional.of(school));
        when(userRepository.findById(teacher.getUid())).thenReturn(Optional.of(teacher));
        when(userRepository.findById(otherTeacher.getUid())).thenReturn(Optional.of(otherTeacher));
        when(userRepository.findById(admin.getUid())).thenReturn(Optional.of(admin));
        when(userRepository.findById(student.getUid())).thenReturn(Optional.of(student));
        when(classroomRepository.findByIdAndSchoolIdAndDeletedAtIsNull(classId, school.getId()))
                .thenReturn(Optional.of(classroom));
        when(classLocalContentRepo.findClassIdsByEntityIdAndEntityType(any(), any())).thenReturn(List.of());
        when(classLocalContentRepo.findByEntityIdInAndEntityType(any(), any())).thenReturn(List.of());
        when(assignmentRepository.findByAssignmentTypeInAndTargetIdInAndStatusNotAndDeletedAtIsNull(any(), any(), any()))
                .thenReturn(List.of());
    }

    @AfterEach
    void tearDown() {
        SecurityContextHolder.clearContext();
    }

    private HistoricalContext newLocalContext(UUID id, User creator, ContentScope scope, boolean published) {
        return HistoricalContext.builder()
                .contextId(id)
                .name("Su dia phuong")
                .description("Mo ta su dia phuong")
                .school(school)
                .createdBy(creator)
                .approvedBy(published ? creator : null)
                .contentScope(scope)
                .isPublished(published)
                .contentStatus(published ? ContentStatus.ACTIVE : ContentStatus.DRAFT)
                .build();
    }

    private Character newLocalCharacter(UUID id, User creator, ContentScope scope, boolean published) {
        return Character.builder()
                .characterId(id)
                .name("Anh hung dia phuong")
                .background("Tieu su nhan vat")
                .school(school)
                .createdBy(creator)
                .approvedBy(published ? creator : null)
                .contentScope(scope)
                .isPublished(published)
                .contentStatus(published ? ContentStatus.ACTIVE : ContentStatus.DRAFT)
                .historicalContexts(new HashSet<>())
                .build();
    }

    private Map<String, Object> validBattleMap() {
        Map<String, Object> map = new LinkedHashMap<>();
        map.put("version", 1);
        map.put("mode", "custom");
        map.put("imageUrl", "https://cdn/map.png");
        map.put("imageSource", "Local Archive");
        map.put("symbols", List.of(Map.of("type", "arrow")));
        return map;
    }

    // ── TEACHER: Context CRUD & Queries ──────────────────────────────────────

    @Test
    void createLocalContext_rejectsWhenPolicyNotAccepted() {
        school.setLocalHistoryPolicyAccepted(false);
        CreateLocalContextRequest req = CreateLocalContextRequest.builder()
                .name("Lich su tinh").description("Mo ta chi tiet lich su tinh").build();

        assertThatThrownBy(() -> service.createLocalContext(req, teacherPrincipal))
                .isInstanceOf(InvalidRequestException.class);
    }

    @Test
    void createLocalContext_happyPath_publishedWithBattleMapAndClasses() {
        UUID ctxId = UUID.randomUUID();
        CreateLocalContextRequest req = CreateLocalContextRequest.builder()
                .name("Lich su tinh")
                .description("Mo ta chi tiet lich su tinh")
                .era(EventEra.MODERN)
                .category(EventCategory.WAR)
                .year(1945)
                .startYear(1945)
                .endYear(1946)
                .isBC(false)
                .location("Ha Noi")
                .imageUrl("https://cdn/img.png")
                .videoUrl("https://cdn/vid.mp4")
                .latitude(21.0285)
                .longitude(105.8542)
                .contentScope(ContentScope.CLASS_ONLY)
                .isPublished(true)
                .classIds(List.of(classId.toString()))
                .battleMap(validBattleMap())
                .build();

        when(localContextRepo.save(any(HistoricalContext.class))).thenAnswer(inv -> {
            HistoricalContext saved = inv.getArgument(0);
            saved.setContextId(ctxId);
            return saved;
        });

        LocalContentResponse res = service.createLocalContext(req, teacherPrincipal);

        assertThat(res.getId()).isEqualTo(ctxId.toString());
        assertThat(res.getStatus()).isEqualTo(ContentStatus.ACTIVE);
        assertThat(res.getType()).isEqualTo("CONTEXT");
        assertThat(res.getBattleMap()).isNotNull();
        verify(classLocalContentRepo).save(any(ClassLocalContent.class));
    }

    @Test
    void createLocalContext_draftAndValidatesBattleMapErrors() {
        UUID ctxId = UUID.randomUUID();
        CreateLocalContextRequest draftReq = CreateLocalContextRequest.builder()
                .name("Draft Local")
                .description("Draft description")
                .isPublished(false)
                .contentScope(null)
                .isBC(null)
                .build();
        when(localContextRepo.save(any(HistoricalContext.class))).thenAnswer(inv -> {
            HistoricalContext saved = inv.getArgument(0);
            saved.setContextId(ctxId);
            return saved;
        });

        LocalContentResponse draft = service.createLocalContext(draftReq, teacherPrincipal);
        assertThat(draft.getStatus()).isEqualTo(ContentStatus.DRAFT);
        assertThat(draft.getContentScope()).isEqualTo(ContentScope.CLASS_ONLY);

        // BattleMap validations
        Map<String, Object> badVer = validBattleMap();
        badVer.put("version", 99);
        assertThatThrownBy(() -> service.createLocalContext(
                CreateLocalContextRequest.builder().name("A").description("Desc").battleMap(badVer).build(), teacherPrincipal))
                .isInstanceOf(InvalidRequestException.class);

        Map<String, Object> badMode = validBattleMap();
        badMode.put("mode", "unknown");
        assertThatThrownBy(() -> service.createLocalContext(
                CreateLocalContextRequest.builder().name("A").description("Desc").battleMap(badMode).build(), teacherPrincipal))
                .isInstanceOf(InvalidRequestException.class);

        Map<String, Object> blankImg = validBattleMap();
        blankImg.put("imageUrl", "");
        assertThatThrownBy(() -> service.createLocalContext(
                CreateLocalContextRequest.builder().name("A").description("Desc").battleMap(blankImg).build(), teacherPrincipal))
                .isInstanceOf(InvalidRequestException.class);

        Map<String, Object> longSrc = validBattleMap();
        longSrc.put("imageSource", "x".repeat(501));
        assertThatThrownBy(() -> service.createLocalContext(
                CreateLocalContextRequest.builder().name("A").description("Desc").battleMap(longSrc).build(), teacherPrincipal))
                .isInstanceOf(InvalidRequestException.class);

        Map<String, Object> badSym = validBattleMap();
        badSym.put("symbols", List.of(Map.of("type", "laser")));
        assertThatThrownBy(() -> service.createLocalContext(
                CreateLocalContextRequest.builder().name("A").description("Desc").battleMap(badSym).build(), teacherPrincipal))
                .isInstanceOf(InvalidRequestException.class);

        assertThatThrownBy(() -> service.createLocalContext(
                CreateLocalContextRequest.builder().name("A").description("Desc").battleMap("{bad-json").build(), teacherPrincipal))
                .isInstanceOf(InvalidRequestException.class);
    }

    @Test
    void deleteLocalBattleMap_clearsOnlyTheMap_andIsRefusedWhileAssigned() {
        UUID ctxId = UUID.randomUUID();
        HistoricalContext ctx = newLocalContext(ctxId, teacher, ContentScope.CLASS_ONLY, true);
        String name = ctx.getName();
        ctx.setBattleMap("{\"version\":1}");
        when(localContextRepo.findByIdAndSchool(ctxId, school.getId())).thenReturn(Optional.of(ctx));

        when(assignmentRepository.existsByAssignmentTypeAndTargetIdAndStatusNotAndDeletedAtIsNull(
                AssignmentType.BATTLE_MAP_MEMORY, ctxId, AssignmentStatus.CANCELLED)).thenReturn(true);
        assertThatThrownBy(() -> service.deleteLocalBattleMap(ctxId.toString(), teacherPrincipal))
                .isInstanceOf(InvalidRequestException.class);
        assertThat(ctx.getBattleMap()).isNotNull();

        when(assignmentRepository.existsByAssignmentTypeAndTargetIdAndStatusNotAndDeletedAtIsNull(
                AssignmentType.BATTLE_MAP_MEMORY, ctxId, AssignmentStatus.CANCELLED)).thenReturn(false);
        when(localContextRepo.save(any(HistoricalContext.class))).thenAnswer(inv -> inv.getArgument(0));
        LocalContentResponse response = service.deleteLocalBattleMap(ctxId.toString(), teacherPrincipal);
        assertThat(ctx.getBattleMap()).isNull();
        assertThat(response.getBattleMap()).isNull();
        assertThat(response.getName()).isEqualTo(name);
    }

    @Test
    void deleteLocalBattleMap_refusedForAColleaguesContext() {
        UUID ctxId = UUID.randomUUID();
        User colleague = User.builder().uid(UUID.randomUUID()).userName("gv2").build();
        HistoricalContext ctx = newLocalContext(ctxId, colleague, ContentScope.SCHOOL_WIDE, true);
        ctx.setBattleMap("{\"version\":1}");
        when(localContextRepo.findByIdAndSchool(ctxId, school.getId())).thenReturn(Optional.of(ctx));

        assertThatThrownBy(() -> service.deleteLocalBattleMap(ctxId.toString(), teacherPrincipal))
                .isInstanceOf(com.historytalk.exception.ForbiddenException.class);
        assertThat(ctx.getBattleMap()).isNotNull();
    }

    @Test
    void updateLocalContext_patchesAllFields_andChecksAssignmentGuards() {
        UUID ctxId = UUID.randomUUID();
        HistoricalContext ctx = newLocalContext(ctxId, teacher, ContentScope.CLASS_ONLY, true);
        when(localContextRepo.findByIdAndSchool(ctxId, school.getId())).thenReturn(Optional.of(ctx));
        when(localContextRepo.save(any(HistoricalContext.class))).thenAnswer(inv -> inv.getArgument(0));

        // Non-gradable battleMap rejected when referenced by BATTLE_MAP_MEMORY assignment
        when(assignmentRepository.existsByAssignmentTypeAndTargetIdAndStatusNotAndDeletedAtIsNull(
                AssignmentType.BATTLE_MAP_MEMORY, ctxId, AssignmentStatus.CANCELLED)).thenReturn(true);
        UpdateLocalContextRequest mapReq = UpdateLocalContextRequest.builder()
                .battleMap(Map.of("version", 1, "mode", "image", "imageUrl", "https://cdn/img.png"))
                .build();
        assertThatThrownBy(() -> service.updateLocalContext(ctxId.toString(), mapReq, teacherPrincipal))
                .isInstanceOf(InvalidRequestException.class);

        // Non-playable storyScript rejected when referenced by VISUAL_NOVEL_READING assignment
        when(assignmentRepository.existsByAssignmentTypeAndTargetIdAndStatusNotAndDeletedAtIsNull(
                AssignmentType.BATTLE_MAP_MEMORY, ctxId, AssignmentStatus.CANCELLED)).thenReturn(false);
        when(assignmentRepository.existsByAssignmentTypeAndTargetIdAndStatusNotAndDeletedAtIsNull(
                AssignmentType.VISUAL_NOVEL_READING, ctxId, AssignmentStatus.CANCELLED)).thenReturn(true);
        UpdateLocalContextRequest storyReq = UpdateLocalContextRequest.builder().build();
        storyReq.setStoryScript(null);
        assertThatThrownBy(() -> service.updateLocalContext(ctxId.toString(), storyReq, teacherPrincipal))
                .isInstanceOf(InvalidRequestException.class);

        // Happy path full patch
        when(assignmentRepository.existsByAssignmentTypeAndTargetIdAndStatusNotAndDeletedAtIsNull(any(), any(), any()))
                .thenReturn(false);
        UpdateLocalContextRequest fullReq = UpdateLocalContextRequest.builder()
                .name("Ten moi")
                .description("Mo ta moi chi tiet")
                .era(EventEra.CONTEMPORARY)
                .category(EventCategory.CULTURE)
                .year(1975)
                .startYear(1974)
                .endYear(1975)
                .isBC(false)
                .location("Sai Gon")
                .imageUrl("https://cdn/new.png")
                .videoUrl("https://cdn/new.mp4")
                .latitude(10.76)
                .longitude(106.66)
                .battleMap(validBattleMap())
                .isPublished(false)
                .contentScope(ContentScope.SCHOOL_WIDE)
                .classIds(List.of())
                .build();
        fullReq.setStoryScript(null);

        LocalContentResponse res = service.updateLocalContext(ctxId.toString(), fullReq, teacherPrincipal);

        assertThat(res.getName()).isEqualTo("Ten moi");
        assertThat(res.getStatus()).isEqualTo(ContentStatus.DRAFT);
        assertThat(res.getContentScope()).isEqualTo(ContentScope.SCHOOL_WIDE);
        verify(classLocalContentRepo).deleteByEntityIdAndEntityType(ctxId, EntityType.CONTEXT);
    }

    @Test
    void getLocalContextById_andGetLocalContexts_withStatusFilterAndEmptyPage() {
        UUID ctxId = UUID.randomUUID();
        HistoricalContext classOnlyCtx = newLocalContext(ctxId, teacher, ContentScope.CLASS_ONLY, true);
        HistoricalContext schoolWideCtx = newLocalContext(UUID.randomUUID(), teacher, ContentScope.SCHOOL_WIDE, false);
        schoolWideCtx.setContentStatus(null); // exercises fallback derivation to DRAFT
        schoolWideCtx.setBattleMap("corrupt-json"); // exercises deserializeJson catch block

        when(localContextRepo.findByIdAndSchool(ctxId, school.getId())).thenReturn(Optional.of(classOnlyCtx));
        assertThat(service.getLocalContextById(ctxId.toString(), teacherPrincipal).getId()).isEqualTo(ctxId.toString());
        assertThatThrownBy(() -> service.getLocalContextById(ctxId.toString(), otherTeacherPrincipal))
                .isInstanceOf(ForbiddenException.class);

        when(localContextRepo.findByIdAndSchool(schoolWideCtx.getContextId(), school.getId()))
                .thenReturn(Optional.of(schoolWideCtx));
        LocalContentResponse swRes = service.getLocalContextById(schoolWideCtx.getContextId().toString(), otherTeacherPrincipal);
        assertThat(swRes.getStatus()).isEqualTo(ContentStatus.DRAFT);
        assertThat(swRes.getBattleMap()).isEqualTo("corrupt-json");

        // getLocalContexts with status filter
        ClassLocalContent clc = ClassLocalContent.builder().entityId(ctxId).classId(classId).build();
        when(localContextRepo.findVisibleToTeacher(eq(school.getId()), eq(teacher.getUid()), eq("su"), any(Pageable.class)))
                .thenReturn(new PageImpl<>(List.of(classOnlyCtx, schoolWideCtx)));
        when(classLocalContentRepo.findByEntityIdInAndEntityType(any(), eq(EntityType.CONTEXT))).thenReturn(List.of(clc));

        PaginatedResponse<LocalContentResponse> filtered = service.getLocalContexts(" su ", "ACTIVE", 1, 10, teacherPrincipal);
        assertThat(filtered.getContent()).hasSize(1);
        assertThat(filtered.getTotalElements()).isEqualTo(1L);

        PaginatedResponse<LocalContentResponse> unfiltered = service.getLocalContexts(" su ", null, 1, 10, teacherPrincipal);
        assertThat(unfiltered.getContent()).hasSize(2);

        // Empty page
        when(localContextRepo.findVisibleToTeacher(eq(school.getId()), eq(teacher.getUid()), eq(""), any(Pageable.class)))
                .thenReturn(Page.empty());
        assertThat(service.getLocalContexts(null, "", 1, 10, teacherPrincipal).getContent()).isEmpty();
    }

    // ── TEACHER: Character CRUD & Queries ────────────────────────────────────

    @Test
    void createLocalCharacter_rejectsPolicy_andHappyPathWithContextAndClasses() {
        school.setLocalHistoryPolicyAccepted(false);
        assertThatThrownBy(() -> service.createLocalCharacter(
                CreateLocalCharacterRequest.builder().name("NV").background("BG").build(), teacherPrincipal))
                .isInstanceOf(InvalidRequestException.class);

        school.setLocalHistoryPolicyAccepted(true);
        UUID ctxId = UUID.randomUUID();
        UUID charId = UUID.randomUUID();
        HistoricalContext ctx = newLocalContext(ctxId, teacher, ContentScope.SCHOOL_WIDE, true);
        when(localContextRepo.findByIdAndSchool(ctxId, school.getId())).thenReturn(Optional.of(ctx));
        when(localCharacterRepo.save(any(Character.class))).thenAnswer(inv -> {
            Character c = inv.getArgument(0);
            c.setCharacterId(charId);
            return c;
        });

        CreateLocalCharacterRequest req = CreateLocalCharacterRequest.builder()
                .name("Nguyen Trai")
                .title("Anh hung dan toc")
                .background("Nha van hoa kiet xuat")
                .personality("Khoan hoa")
                .voiceId(CharacterVoices.DEFAULT_VOICE)
                .selfPronoun("ta")
                .addressPronoun("con")
                .imageUrl("https://cdn/nt.png")
                .modelUrl("https://cdn/nt.glb")
                .bornYear(1380).bornMonth(1).bornDay(1).isBornBc(false)
                .deathYear(1442).deathMonth(9).deathDay(19).isDeathBc(false)
                .contentScope(ContentScope.CLASS_ONLY)
                .isPublished(true)
                .contextIds(List.of(ctxId.toString()))
                .classIds(List.of(classId.toString()))
                .build();

        LocalContentResponse res = service.createLocalCharacter(req, teacherPrincipal);

        assertThat(res.getId()).isEqualTo(charId.toString());
        assertThat(res.getType()).isEqualTo("CHARACTER");
        assertThat(res.getContextIds()).containsExactly(ctxId.toString());
        verify(classLocalContentRepo).save(any(ClassLocalContent.class));
    }

    @Test
    void updateLocalCharacter_andDeleteLocalCharacter_withCascades() {
        UUID charId = UUID.randomUUID();
        UUID ctxId = UUID.randomUUID();
        HistoricalContext ctx = newLocalContext(ctxId, teacher, ContentScope.SCHOOL_WIDE, true);
        Character character = newLocalCharacter(charId, teacher, ContentScope.CLASS_ONLY, true);

        when(localCharacterRepo.findByIdAndSchool(charId, school.getId())).thenReturn(Optional.of(character));
        when(localContextRepo.findByIdAndSchool(ctxId, school.getId())).thenReturn(Optional.of(ctx));
        when(localCharacterRepo.save(any(Character.class))).thenAnswer(inv -> inv.getArgument(0));

        UpdateLocalCharacterRequest req = UpdateLocalCharacterRequest.builder()
                .name("Ten nhan vat moi")
                .background("Tieu su moi")
                .title("Danh hieu moi")
                .personality("Tinh cach moi")
                .voiceId(CharacterVoices.DEFAULT_VOICE)
                .selfPronoun("toi")
                .addressPronoun("ban")
                .imageUrl("https://cdn/c.png")
                .modelUrl("https://cdn/c.glb")
                .bornYear(1900).bornMonth(2).bornDay(3).isBornBc(false)
                .deathYear(1970).deathMonth(4).deathDay(5).isDeathBc(false)
                .isPublished(false)
                .contentScope(ContentScope.SCHOOL_WIDE)
                .contextIds(List.of(ctxId.toString()))
                .classIds(List.of(classId.toString()))
                .build();

        LocalContentResponse updated = service.updateLocalCharacter(charId.toString(), req, teacherPrincipal);
        assertThat(updated.getName()).isEqualTo("Ten nhan vat moi");
        assertThat(updated.getStatus()).isEqualTo(ContentStatus.DRAFT);

        // Delete character with docs, chat sessions, messages, and cascade helper
        Document doc = Document.builder().docId(UUID.randomUUID()).build();
        Message activeMsg = Message.builder().messageId(UUID.randomUUID()).deletedAt(null).build();
        ChatSession session = ChatSession.builder()
                .sessionId(UUID.randomUUID())
                .messages(new ArrayList<>(List.of(activeMsg)))
                .build();
        when(documentRepository.findByEntityIdAndEntityTypeOrderByUploadDateDesc(charId, EntityType.CHARACTER, false))
                .thenReturn(List.of(doc));
        when(chatSessionRepository.findByCharacter_CharacterIdAndDeletedAtIsNull(charId))
                .thenReturn(List.of(session));

        service.deleteLocalCharacter(charId.toString(), teacherPrincipal);

        assertThat(character.getDeletedAt()).isNotNull();
        assertThat(doc.getDeletedAt()).isNotNull();
        assertThat(session.getDeletedAt()).isNotNull();
        assertThat(activeMsg.getDeletedAt()).isNotNull();
        verify(cascadeSoftDeleteHelper).softDeleteAssignmentsByTypeAndTarget(
                eq(AssignmentType.AI_CHAT_ROLEPLAY), eq(charId), any(LocalDateTime.class));
    }

    @Test
    void getLocalCharacterById_andGetLocalCharacters_andGetCharacterPublishedStories() {
        UUID charId = UUID.randomUUID();
        UUID ctxId = UUID.randomUUID();
        String publishedStory = "{\"version\":1,\"title\":\"Chuyen hay\",\"status\":\"published\",\"narratorId\":\""
                + charId + "\",\"nodes\":[],\"edges\":[]}";
        HistoricalContext ctx = newLocalContext(ctxId, teacher, ContentScope.SCHOOL_WIDE, true);
        ctx.setStoryScript(publishedStory);

        Character classOnlyChar = newLocalCharacter(charId, teacher, ContentScope.CLASS_ONLY, true);
        classOnlyChar.setHistoricalContexts(new HashSet<>(Set.of(ctx)));

        when(localCharacterRepo.findByIdAndSchool(charId, school.getId())).thenReturn(Optional.of(classOnlyChar));

        assertThat(service.getLocalCharacterById(charId.toString(), teacherPrincipal).getId()).isEqualTo(charId.toString());
        assertThatThrownBy(() -> service.getLocalCharacterById(charId.toString(), otherTeacherPrincipal))
                .isInstanceOf(ForbiddenException.class);

        List<LocalStoryUsageResponse> usages = service.getCharacterPublishedStories(charId.toString(), teacherPrincipal);
        assertThat(usages).hasSize(1);
        assertThat(usages.get(0).contextId()).isEqualTo(ctxId.toString());

        when(localCharacterRepo.findVisibleToTeacher(eq(school.getId()), eq(teacher.getUid()), eq(""), any(Pageable.class)))
                .thenReturn(new PageImpl<>(List.of(classOnlyChar)));
        assertThat(service.getLocalCharacters(null, "ACTIVE", 1, 10, teacherPrincipal).getContent()).hasSize(1);
        assertThat(service.getLocalCharacters(null, null, 1, 10, teacherPrincipal).getContent()).hasSize(1);
    }

    // ── Submit, Status Transitions & School Admin Panel ──────────────────────

    @Test
    void submitAndStatusTransitions_coverAllContentStatuses_andAdminApproval() {
        UUID ctxId = UUID.randomUUID();
        UUID charId = UUID.randomUUID();
        HistoricalContext ctx = newLocalContext(ctxId, teacher, ContentScope.SCHOOL_WIDE, false);
        Character character = newLocalCharacter(charId, teacher, ContentScope.SCHOOL_WIDE, false);

        when(localContextRepo.findByIdAndSchool(ctxId, school.getId())).thenReturn(Optional.of(ctx));
        when(localCharacterRepo.findByIdAndSchool(charId, school.getId())).thenReturn(Optional.of(character));
        when(localContextRepo.save(any(HistoricalContext.class))).thenAnswer(inv -> inv.getArgument(0));
        when(localCharacterRepo.save(any(Character.class))).thenAnswer(inv -> inv.getArgument(0));

        assertThat(service.submitLocalContext(ctxId.toString(), teacherPrincipal).getStatus()).isEqualTo(ContentStatus.ACTIVE);
        assertThat(service.submitLocalCharacter(charId.toString(), teacherPrincipal).getStatus()).isEqualTo(ContentStatus.ACTIVE);

        for (ContentStatus st : ContentStatus.values()) {
            UpdateLocalContentStatusRequest req = UpdateLocalContentStatusRequest.builder()
                    .status(st).note("Note " + st).build();
            assertThat(service.updateLocalContextStatus(ctxId.toString(), req, teacherPrincipal).getStatus()).isEqualTo(st);
            assertThat(service.updateLocalCharacterStatus(charId.toString(), req, teacherPrincipal).getStatus()).isEqualTo(st);
            assertThat(service.approveLocalContext(ctxId.toString(), req, adminPrincipal).getStatus()).isEqualTo(st);
            assertThat(service.approveLocalCharacter(charId.toString(), req, adminPrincipal).getStatus()).isEqualTo(st);
        }
    }

    @Test
    void schoolAdminList_parsesScopeAndFiltersByStatus() {
        HistoricalContext ctx = newLocalContext(UUID.randomUUID(), teacher, ContentScope.SCHOOL_WIDE, true);
        Character ch = newLocalCharacter(UUID.randomUUID(), teacher, ContentScope.SCHOOL_WIDE, true);

        when(localContextRepo.findAllBySchool(eq(school.getId()), eq(""), eq(ContentScope.SCHOOL_WIDE), any(Pageable.class)))
                .thenReturn(new PageImpl<>(List.of(ctx)));
        when(localCharacterRepo.findAllBySchool(eq(school.getId()), eq(""), eq(ContentScope.SCHOOL_WIDE), any(Pageable.class)))
                .thenReturn(new PageImpl<>(List.of(ch)));

        assertThat(service.getSchoolLocalContexts(null, "school_wide", "ACTIVE", 1, 10, adminPrincipal).getContent()).hasSize(1);
        assertThat(service.getSchoolLocalContexts(null, "school_wide", null, 1, 10, adminPrincipal).getContent()).hasSize(1);
        assertThat(service.getSchoolLocalCharacters(null, "SCHOOL_WIDE", "ACTIVE", 1, 10, adminPrincipal).getContent()).hasSize(1);
        assertThat(service.getSchoolLocalCharacters(null, "SCHOOL_WIDE", null, 1, 10, adminPrincipal).getContent()).hasSize(1);

        assertThatThrownBy(() -> service.getSchoolLocalContexts(null, "INVALID_SCOPE", null, 1, 10, adminPrincipal))
                .isInstanceOf(InvalidRequestException.class);
    }

    // ── STUDENT: Published Content Access ────────────────────────────────────

    @Test
    void studentPublishedContent_handlesEnrolledUnenrolledAndScopeChecks() {
        UUID ctxId = UUID.randomUUID();
        UUID charId = UUID.randomUUID();
        HistoricalContext pubCtx = newLocalContext(ctxId, teacher, ContentScope.CLASS_ONLY, true);
        Character pubChar = newLocalCharacter(charId, teacher, ContentScope.CLASS_ONLY, true);

        when(classStudentRepository.findActiveClassroomsByStudentUid(student.getUid())).thenReturn(List.of(classroom));
        when(localContextRepo.findVisibleToStudent(eq(school.getId()), eq(true), any(), eq(""), any(Pageable.class)))
                .thenReturn(new PageImpl<>(List.of(pubCtx)));
        when(localCharacterRepo.findVisibleToStudent(eq(school.getId()), eq(true), any(), eq(""), any(Pageable.class)))
                .thenReturn(new PageImpl<>(List.of(pubChar)));

        assertThat(service.getStudentPublishedLocalContexts(null, classId.toString(), 1, 10, studentPrincipal).getContent()).hasSize(1);
        assertThat(service.getStudentPublishedLocalCharacters(null, null, 1, 10, studentPrincipal).getContent()).hasSize(1);

        // Student requesting unenrolled classId -> ForbiddenException
        assertThatThrownBy(() -> service.getStudentPublishedLocalContexts(null, UUID.randomUUID().toString(), 1, 10, studentPrincipal))
                .isInstanceOf(ForbiddenException.class);
        // Student passing malformed classId -> InvalidRequestException
        assertThatThrownBy(() -> service.getStudentPublishedLocalContexts(null, "not-a-uuid", 1, 10, studentPrincipal))
                .isInstanceOf(InvalidRequestException.class);

        // Detail endpoints: unpublished -> 404, CLASS_ONLY without class -> 403, CLASS_ONLY with class -> ok
        when(localContextRepo.findByIdAndSchool(ctxId, school.getId())).thenReturn(Optional.of(pubCtx));
        when(localCharacterRepo.findByIdAndSchool(charId, school.getId())).thenReturn(Optional.of(pubChar));

        when(classLocalContentRepo.findClassIdsByEntityIdAndEntityType(ctxId, EntityType.CONTEXT)).thenReturn(List.of(classId));
        when(classLocalContentRepo.findClassIdsByEntityIdAndEntityType(charId, EntityType.CHARACTER)).thenReturn(List.of(classId));
        assertThat(service.getPublishedLocalContextById(ctxId.toString(), studentPrincipal).getId()).isEqualTo(ctxId.toString());
        assertThat(service.getPublishedLocalCharacterById(charId.toString(), studentPrincipal).getId()).isEqualTo(charId.toString());

        when(classLocalContentRepo.findClassIdsByEntityIdAndEntityType(ctxId, EntityType.CONTEXT)).thenReturn(List.of());
        when(classLocalContentRepo.findClassIdsByEntityIdAndEntityType(charId, EntityType.CHARACTER)).thenReturn(List.of());
        assertThatThrownBy(() -> service.getPublishedLocalContextById(ctxId.toString(), studentPrincipal))
                .isInstanceOf(ForbiddenException.class);
        assertThatThrownBy(() -> service.getPublishedLocalCharacterById(charId.toString(), studentPrincipal))
                .isInstanceOf(ForbiddenException.class);

        pubCtx.setIsPublished(false);
        pubChar.setIsPublished(false);
        assertThatThrownBy(() -> service.getPublishedLocalContextById(ctxId.toString(), studentPrincipal))
                .isInstanceOf(ResourceNotFoundException.class);
        assertThatThrownBy(() -> service.getPublishedLocalCharacterById(charId.toString(), studentPrincipal))
                .isInstanceOf(ResourceNotFoundException.class);
    }

    // ── DOCUMENTS: Context & Character (Text + PDF) ──────────────────────────

    @Test
    void localContextDocuments_crudAndPdfUpload() throws IOException {
        UUID ctxId = UUID.randomUUID();
        UUID docId = UUID.randomUUID();
        HistoricalContext ctx = newLocalContext(ctxId, teacher, ContentScope.CLASS_ONLY, true);
        Document doc = Document.builder()
                .docId(docId).entityId(ctxId).entityType(EntityType.CONTEXT)
                .createdBy(teacher).title("Doc 1").content("Body").documentType(DocumentType.TEXT)
                .build();

        when(localContextRepo.findByIdAndSchool(ctxId, school.getId())).thenReturn(Optional.of(ctx));
        when(documentRepository.findByEntityIdAndEntityTypeOrderByUploadDateDesc(ctxId, EntityType.CONTEXT, false))
                .thenReturn(List.of(doc));
        when(documentRepository.save(any(Document.class))).thenAnswer(inv -> {
            Document d = inv.getArgument(0);
            if (d.getDocId() == null) d.setDocId(docId);
            return d;
        });

        // List
        assertThat(service.getLocalContextDocuments(ctxId.toString(), teacherPrincipal)).hasSize(1);

        // Add
        CreateHistoricalContextDocumentRequest addReq = CreateHistoricalContextDocumentRequest.builder()
                .title("New Doc").content("Some content").fileUrl("u").build();
        HistoricalContextDocumentResponse added = service.addLocalContextDocument(ctxId.toString(), addReq, teacherPrincipal);
        assertThat(added.getType()).isEqualTo(DocumentType.TEXT);
        verify(aiServiceClient).processDocumentAsync(docId.toString(), ctxId.toString(), "Some content");

        // Update errors & success
        when(documentRepository.findById(docId)).thenReturn(Optional.of(doc));
        UpdateHistoricalContextDocumentRequest updReq = UpdateHistoricalContextDocumentRequest.builder()
                .title("Updated").fileUrl("u2").type(DocumentType.TEXT).content("New Body").build();
        assertThatThrownBy(() -> service.updateLocalContextDocument(ctxId.toString(), docId.toString(), updReq, otherTeacherPrincipal))
                .isInstanceOf(UnauthorizedException.class);

        when(documentProcessorFactory.getStrategy(DocumentType.TEXT)).thenReturn(processorStrategy);
        when(processorStrategy.processContent("New Body")).thenReturn("Processed Body");
        HistoricalContextDocumentResponse updated = service.updateLocalContextDocument(ctxId.toString(), docId.toString(), updReq, teacherPrincipal);
        assertThat(updated.getContent()).isEqualTo("Processed Body");

        // Delete error & success
        assertThatThrownBy(() -> service.deleteLocalContextDocument(ctxId.toString(), docId.toString(), otherTeacherPrincipal))
                .isInstanceOf(ForbiddenException.class);
        service.deleteLocalContextDocument(ctxId.toString(), docId.toString(), teacherPrincipal);
        assertThat(doc.getDeletedAt()).isNotNull();

        // PDF upload: empty file rejected
        MockMultipartFile emptyFile = new MockMultipartFile("file", "empty.pdf", "application/pdf", new byte[0]);
        assertThatThrownBy(() -> service.uploadLocalContextPdfDocument(ctxId.toString(), emptyFile, "Title", teacherPrincipal))
                .isInstanceOf(InvalidRequestException.class);

        // PDF upload: happy path
        MockMultipartFile pdfFile = new MockMultipartFile("file", "lesson.pdf", "application/pdf", "pdf-bytes".getBytes());
        when(pdfExtractionService.extractText(pdfFile))
                .thenReturn(PdfExtractionResponse.builder().rawText("Extracted PDF text").build());
        when(supabaseDocumentStorageService.uploadPdf(eq(EntityType.CONTEXT), eq(ctxId), any(), eq(pdfFile)))
                .thenReturn(new UploadedDocumentFile("context/" + ctxId + "/doc.pdf"));

        HistoricalContextDocumentResponse pdfRes = service.uploadLocalContextPdfDocument(ctxId.toString(), pdfFile, "My PDF", teacherPrincipal);
        assertThat(pdfRes.getTitle()).isEqualTo("My PDF");
        assertThat(pdfRes.getContent()).isEqualTo("Extracted PDF text");
        assertThat(pdfRes.getFileUrl()).contains("context/");

        // PDF upload: extraction & storage exceptions fall back cleanly
        when(pdfExtractionService.extractText(pdfFile)).thenThrow(new IOException("corrupt"));
        when(supabaseDocumentStorageService.uploadPdf(eq(EntityType.CONTEXT), eq(ctxId), any(), eq(pdfFile)))
                .thenThrow(new RuntimeException("storage down"));
        HistoricalContextDocumentResponse fallbackRes = service.uploadLocalContextPdfDocument(ctxId.toString(), pdfFile, null, teacherPrincipal);
        assertThat(fallbackRes.getTitle()).isEqualTo("lesson.pdf");
        assertThat(fallbackRes.getContent()).isEqualTo("lesson.pdf");
    }

    @Test
    void localCharacterDocuments_crudAndPdfUpload() throws IOException {
        UUID charId = UUID.randomUUID();
        UUID docId = UUID.randomUUID();
        Character ch = newLocalCharacter(charId, teacher, ContentScope.CLASS_ONLY, true);
        Document doc = Document.builder()
                .docId(docId).entityId(charId).entityType(EntityType.CHARACTER)
                .createdBy(teacher).title("Char Doc").content("Body").documentType(DocumentType.TEXT)
                .build();

        when(localCharacterRepo.findByIdAndSchool(charId, school.getId())).thenReturn(Optional.of(ch));
        when(documentRepository.findByEntityIdAndEntityTypeOrderByUploadDateDesc(charId, EntityType.CHARACTER, false))
                .thenReturn(List.of(doc));
        when(documentRepository.save(any(Document.class))).thenAnswer(inv -> {
            Document d = inv.getArgument(0);
            if (d.getDocId() == null) d.setDocId(docId);
            return d;
        });

        assertThat(service.getLocalCharacterDocuments(charId.toString(), teacherPrincipal)).hasSize(1);

        CreateHistoricalContextDocumentRequest addReq = CreateHistoricalContextDocumentRequest.builder()
                .title("Char Bio").content("Bio text").build();
        assertThat(service.addLocalCharacterDocument(charId.toString(), addReq, teacherPrincipal).getTitle()).isEqualTo("Char Bio");

        when(documentRepository.findById(docId)).thenReturn(Optional.of(doc));
        UpdateHistoricalContextDocumentRequest updReq = UpdateHistoricalContextDocumentRequest.builder()
                .title("Bio Updated").fileUrl("f").type(DocumentType.TEXT).content("Updated Bio").build();
        assertThatThrownBy(() -> service.updateLocalCharacterDocument(charId.toString(), docId.toString(), updReq, otherTeacherPrincipal))
                .isInstanceOf(UnauthorizedException.class);

        when(documentProcessorFactory.getStrategy(DocumentType.TEXT)).thenReturn(processorStrategy);
        when(processorStrategy.processContent("Updated Bio")).thenReturn("Processed Bio");
        assertThat(service.updateLocalCharacterDocument(charId.toString(), docId.toString(), updReq, teacherPrincipal).getContent())
                .isEqualTo("Processed Bio");

        assertThatThrownBy(() -> service.deleteLocalCharacterDocument(charId.toString(), docId.toString(), otherTeacherPrincipal))
                .isInstanceOf(ForbiddenException.class);
        service.deleteLocalCharacterDocument(charId.toString(), docId.toString(), teacherPrincipal);
        assertThat(doc.getDeletedAt()).isNotNull();

        MockMultipartFile emptyFile = new MockMultipartFile("file", "e.pdf", "application/pdf", new byte[0]);
        assertThatThrownBy(() -> service.uploadLocalCharacterPdfDocument(charId.toString(), emptyFile, null, teacherPrincipal))
                .isInstanceOf(InvalidRequestException.class);

        MockMultipartFile pdfFile = new MockMultipartFile("file", "bio.pdf", "application/pdf", "bytes".getBytes());
        when(pdfExtractionService.extractText(pdfFile))
                .thenReturn(PdfExtractionResponse.builder().rawText("Char PDF text").build());
        when(supabaseDocumentStorageService.uploadPdf(eq(EntityType.CHARACTER), eq(charId), any(), eq(pdfFile)))
                .thenReturn(new UploadedDocumentFile("character/" + charId + "/doc.pdf"));

        HistoricalContextDocumentResponse pdfRes = service.uploadLocalCharacterPdfDocument(charId.toString(), pdfFile, "Char PDF", teacherPrincipal);
        assertThat(pdfRes.getContent()).isEqualTo("Char PDF text");
    }

    // ── Linking & Character Contexts ─────────────────────────────────────────

    @Test
    void linkUnlinkAndGetCharacterContexts() {
        UUID charId = UUID.randomUUID();
        UUID ctxId = UUID.randomUUID();
        HistoricalContext activeCtx = newLocalContext(ctxId, teacher, ContentScope.SCHOOL_WIDE, true);
        HistoricalContext deletedCtx = newLocalContext(UUID.randomUUID(), teacher, ContentScope.SCHOOL_WIDE, true);
        deletedCtx.setDeletedAt(LocalDateTime.now(ZoneOffset.UTC));

        Character ch = newLocalCharacter(charId, teacher, ContentScope.SCHOOL_WIDE, true);
        when(localCharacterRepo.findByIdAndSchool(charId, school.getId())).thenReturn(Optional.of(ch));
        when(localContextRepo.findByIdAndSchool(ctxId, school.getId())).thenReturn(Optional.of(activeCtx));

        // Link
        service.linkCharacterToContext(charId.toString(), ctxId.toString(), teacherPrincipal);
        assertThat(ch.getHistoricalContexts()).contains(activeCtx);

        // Get active contexts (ignores deletedCtx)
        ch.getHistoricalContexts().add(deletedCtx);
        List<LocalContentResponse> linked = service.getCharacterContexts(charId.toString(), teacherPrincipal);
        assertThat(linked).hasSize(1);
        assertThat(linked.get(0).getId()).isEqualTo(ctxId.toString());

        // Unlink
        service.unlinkCharacterFromContext(charId.toString(), ctxId.toString(), teacherPrincipal);
        assertThat(ch.getHistoricalContexts()).doesNotContain(activeCtx);

        // Only deleted context remaining -> empty list
        assertThat(service.getCharacterContexts(charId.toString(), teacherPrincipal)).isEmpty();
    }

    // ── Trash & Restore (Character + Media cleanup failure tolerance) ────────

    @Test
    void trashAndRestoreLocalCharacter_andPermanentDeleteWithMediaException() {
        UUID charId = UUID.randomUUID();
        LocalDateTime deletedAt = LocalDateTime.of(2026, 11, 1, 10, 0, 0);
        Character trashed = newLocalCharacter(charId, teacher, ContentScope.CLASS_ONLY, true);
        trashed.setDeletedAt(deletedAt);

        when(localCharacterRepo.findTrashBySchoolAndCreator(eq(school.getId()), eq(teacher.getUid()), any(Pageable.class)))
                .thenReturn(new PageImpl<>(List.of(trashed)));
        assertThat(service.getTrashedCharacters(1, 10, teacherPrincipal).getContent()).hasSize(1);

        Document doc = Document.builder().docId(UUID.randomUUID()).deletedAt(deletedAt).build();
        Message msg = Message.builder().messageId(UUID.randomUUID()).deletedAt(deletedAt).build();
        ChatSession session = ChatSession.builder()
                .sessionId(UUID.randomUUID())
                .deletedAt(deletedAt)
                .messages(new ArrayList<>(List.of(msg)))
                .build();

        when(localCharacterRepo.findTrashedByIdAndSchool(charId, school.getId())).thenReturn(Optional.of(trashed));
        when(localCharacterRepo.save(any(Character.class))).thenAnswer(inv -> inv.getArgument(0));
        when(documentRepository.findByEntityIdAndEntityTypeOrderByUploadDateDesc(charId, EntityType.CHARACTER, true))
                .thenReturn(List.of(doc));
        when(chatSessionRepository.findByCharacter_CharacterIdAndDeletedAt(charId, deletedAt))
                .thenReturn(List.of(session));

        LocalContentResponse restored = service.restoreLocalCharacter(charId.toString(), teacherPrincipal);
        assertThat(restored.getStatus()).isEqualTo(ContentStatus.ACTIVE);
        assertThat(doc.getDeletedAt()).isNull();
        assertThat(session.getDeletedAt()).isNull();
        assertThat(msg.getDeletedAt()).isNull();
        verify(cascadeSoftDeleteHelper).restoreAssignmentsByTypeAndTarget(AssignmentType.AI_CHAT_ROLEPLAY, charId, deletedAt);

        // Permanent delete with media storage exception (swallowed & logged)
        DocumentMediaMetadata media = DocumentMediaMetadata.builder()
                .entityType(EntityType.CHARACTER).entityId(charId)
                .mediaType(MediaType.IMAGE_2D).storagePath("char/img.png").build();
        when(mediaMetadataRepository.findAllByEntityTypeAndEntityId(EntityType.CHARACTER, charId)).thenReturn(List.of(media));
        doThrow(new RuntimeException("storage error")).when(supabaseDocumentStorageService).deleteFile("char/img.png");

        service.permanentDeleteLocalCharacter(charId.toString(), teacherPrincipal);
        verify(mediaMetadataRepository).delete(media);
        verify(localCharacterRepo).delete(trashed);
    }

    // ── Local Quizzes & Questions ────────────────────────────────────────────

    @Test
    void localQuizzes_crudTogglePublishAndQuestions() {
        UUID ctxId = UUID.randomUUID();
        UUID quizId = UUID.randomUUID();
        HistoricalContext ctx = newLocalContext(ctxId, teacher, ContentScope.SCHOOL_WIDE, true);
        Quiz quiz = Quiz.builder()
                .quizId(quizId)
                .title("Quiz Dia Phuong")
                .historicalContext(ctx)
                .createdBy(teacher)
                .isPublished(false)
                .build();
        QuizStaffResponse staffResp = QuizStaffResponse.builder().quizId(quizId.toString()).title("Quiz Dia Phuong").build();

        when(localContextRepo.findByIdAndSchool(ctxId, school.getId())).thenReturn(Optional.of(ctx));
        when(quizRepository.findByContextIdAndDeletedAtIsNull(eq(ctxId), any(Pageable.class)))
                .thenReturn(new PageImpl<>(List.of(quiz)));
        when(quizService.getQuizByIdForStaff(quizId.toString())).thenReturn(staffResp);

        // List & Create
        assertThat(service.getLocalContextQuizzes(ctxId.toString(), 1, 10, teacherPrincipal).getContent()).hasSize(1);

        CreateQuizRequest createQuizReq = new CreateQuizRequest();
        when(quizService.createQuiz(createQuizReq, teacher.getUid())).thenReturn(staffResp);
        assertThat(service.createLocalQuiz(ctxId.toString(), createQuizReq, teacherPrincipal)).isSameAs(staffResp);
        assertThat(createQuizReq.getContextId()).isEqualTo(ctxId.toString());

        // getLocalQuizById
        when(quizRepository.findById(quizId)).thenReturn(Optional.of(quiz));
        assertThat(service.getLocalQuizById(quizId.toString(), teacherPrincipal)).isSameAs(staffResp);

        // Update & Delete & Questions
        UpdateQuizRequest updQuizReq = new UpdateQuizRequest();
        when(quizService.updateQuiz(quizId.toString(), updQuizReq)).thenReturn(staffResp);
        assertThat(service.updateLocalQuiz(quizId.toString(), updQuizReq, teacherPrincipal)).isSameAs(staffResp);

        QuestionRequest qReq = new QuestionRequest();
        QuestionResponse qResp = new QuestionResponse();
        when(quizService.addQuestion(quizId.toString(), qReq)).thenReturn(qResp);
        assertThat(service.addLocalQuizQuestion(quizId.toString(), qReq, teacherPrincipal)).isSameAs(qResp);

        service.updateLocalQuizQuestion(quizId.toString(), "q-1", qReq, teacherPrincipal);
        verify(quizService).updateQuestion(quizId.toString(), "q-1", qReq);

        service.deleteLocalQuizQuestion(quizId.toString(), "q-1", teacherPrincipal);
        verify(quizService).deleteQuestion(quizId.toString(), "q-1");

        // Toggle publish: false -> true
        service.togglePublishLocalQuiz(quizId.toString(), teacherPrincipal);
        assertThat(quiz.getIsPublished()).isTrue();

        // Toggle unpublish blocked by assignment
        when(assignmentRepository.existsByAssignmentTypeAndTargetIdAndStatusNotAndDeletedAtIsNull(
                AssignmentType.QUIZ_TEST, quizId, AssignmentStatus.CANCELLED)).thenReturn(true);
        assertThatThrownBy(() -> service.togglePublishLocalQuiz(quizId.toString(), teacherPrincipal))
                .isInstanceOf(InvalidRequestException.class);

        // Toggle unpublish allowed when no assignment
        when(assignmentRepository.existsByAssignmentTypeAndTargetIdAndStatusNotAndDeletedAtIsNull(
                AssignmentType.QUIZ_TEST, quizId, AssignmentStatus.CANCELLED)).thenReturn(false);
        service.togglePublishLocalQuiz(quizId.toString(), teacherPrincipal);
        assertThat(quiz.getIsPublished()).isFalse();

        // Delete quiz
        service.deleteLocalQuiz(quizId.toString(), teacherPrincipal);
        verify(quizService).softDeleteQuiz(quizId.toString());

        // Non-owner cannot edit quiz
        assertThatThrownBy(() -> service.deleteLocalQuiz(quizId.toString(), otherTeacherPrincipal))
                .isInstanceOf(ForbiddenException.class);

        // Wrong school cannot read quiz
        School otherSchool = School.builder().id(UUID.randomUUID()).name("Other").build();
        ctx.setSchool(otherSchool);
        assertThatThrownBy(() -> service.getLocalQuizById(quizId.toString(), teacherPrincipal))
                .isInstanceOf(UnauthorizedException.class);
        assertThatThrownBy(() -> service.deleteLocalQuiz(quizId.toString(), teacherPrincipal))
                .isInstanceOf(ForbiddenException.class);

        // Deleted quiz -> 404
        quiz.setDeletedAt(LocalDateTime.now(ZoneOffset.UTC));
        assertThatThrownBy(() -> service.getLocalQuizById(quizId.toString(), teacherPrincipal))
                .isInstanceOf(ResourceNotFoundException.class);
        assertThatThrownBy(() -> service.deleteLocalQuiz(quizId.toString(), teacherPrincipal))
                .isInstanceOf(ResourceNotFoundException.class);
    }

    // ── Principal & School Resolution ────────────────────────────────────────

    @Test
    void resolvePrincipalAndSchool_handlesNullPrincipalSecurityContextAndMissingSchool() {
        // Null principal + empty SecurityContext -> UnauthorizedException
        assertThatThrownBy(() -> service.getTrashedContexts(1, 10, null))
                .isInstanceOf(UnauthorizedException.class);

        // Null principal + SecurityContext with unknown user -> UnauthorizedException
        UUID unknownUid = UUID.randomUUID();
        SecurityContextHolder.getContext().setAuthentication(
                new TestingAuthenticationToken(unknownUid.toString(), "x"));
        when(userRepository.findById(unknownUid)).thenReturn(Optional.empty());
        assertThatThrownBy(() -> service.getTrashedContexts(1, 10, null))
                .isInstanceOf(UnauthorizedException.class);

        // Null principal + SecurityContext with valid teacher -> resolves cleanly
        SecurityContextHolder.getContext().setAuthentication(
                new TestingAuthenticationToken(teacher.getUid().toString(), "x"));
        when(localContextRepo.findTrashBySchoolAndCreator(eq(school.getId()), eq(teacher.getUid()), any(Pageable.class)))
                .thenReturn(Page.empty());
        assertThat(service.getTrashedContexts(1, 10, null).getContent()).isEmpty();

        // User without school -> InvalidRequestException
        SecurityContextHolder.clearContext();
        User noSchoolUser = User.builder().uid(UUID.randomUUID()).role(UserRole.TEACHER).school(null).build();
        UserPrincipal noSchoolPrincipal = new UserPrincipal(noSchoolUser);
        assertThatThrownBy(() -> service.getTrashedContexts(1, 10, noSchoolPrincipal))
                .isInstanceOf(InvalidRequestException.class);
    }
}
