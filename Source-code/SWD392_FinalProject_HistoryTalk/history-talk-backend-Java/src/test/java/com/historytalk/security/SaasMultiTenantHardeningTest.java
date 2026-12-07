package com.historytalk.security;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.historytalk.dto.character.CreateCharacterDocumentRequest;
import com.historytalk.dto.historicalContext.CreateHistoricalContextDocumentRequest;
import com.historytalk.dto.historicalContext.CreateHistoricalContextRequest;
import com.historytalk.dto.historicalContext.UpdateHistoricalContextRequest;
import com.historytalk.dto.localcontent.CreateLocalCharacterRequest;
import com.historytalk.dto.quiz.CreateQuizRequest;
import com.historytalk.dto.quiz.QuestionRequest;
import com.historytalk.dto.school.StudentImportContext;
import com.historytalk.dto.school.StudentImportResultDto;
import com.historytalk.dto.trash.BulkTrashActionResponse;
import com.historytalk.entity.character.Character;
import com.historytalk.entity.classroom.Classroom;
import com.historytalk.entity.enums.ContentScope;
import com.historytalk.entity.enums.EntityType;
import com.historytalk.entity.enums.EventCategory;
import com.historytalk.entity.enums.EventEra;
import com.historytalk.entity.enums.QuestionDifficulty;
import com.historytalk.entity.enums.QuestionType;
import com.historytalk.entity.enums.UserRole;
import com.historytalk.entity.historicalContext.HistoricalContext;
import com.historytalk.entity.quiz.Question;
import com.historytalk.entity.quiz.Quiz;
import com.historytalk.entity.school.School;
import com.historytalk.entity.user.User;
import com.historytalk.exception.ForbiddenException;
import com.historytalk.exception.ResourceNotFoundException;
import com.historytalk.repository.CharacterRepository;
import com.historytalk.repository.ChatSessionRepository;
import com.historytalk.repository.ClassLocalContentRepository;
import com.historytalk.repository.DocumentRepository;
import com.historytalk.repository.HistoricalContextRepository;
import com.historytalk.repository.LocalCharacterRepository;
import com.historytalk.repository.LocalContextRepository;
import com.historytalk.repository.QuestionRepository;
import com.historytalk.repository.QuizAnswerDetailRepository;
import com.historytalk.repository.QuizQuestionRepository;
import com.historytalk.repository.QuizRepository;
import com.historytalk.repository.QuizSessionRepository;
import com.historytalk.repository.UserRepository;
import com.historytalk.repository.classroom.ClassStudentRepository;
import com.historytalk.repository.classroom.ClassroomRepository;
import com.historytalk.repository.school.SchoolRepository;
import com.historytalk.service.ai.AiAuthoringServiceImpl;
import com.historytalk.service.character.CharacterDocumentServiceImpl;
import com.historytalk.service.character.CharacterServiceImpl;
import com.historytalk.service.chat.AiServiceClient;
import com.historytalk.service.classroom.ClassroomImportProcessor;
import com.historytalk.service.document.SupabaseDocumentStorageService;
import com.historytalk.service.gamification.GamificationService;
import com.historytalk.service.historicalContext.ContextCascadeRestorer;
import com.historytalk.service.historicalContext.ContextCascadeSoftDeleter;
import com.historytalk.service.historicalContext.HistoricalContextDocumentServiceImpl;
import com.historytalk.service.historicalContext.HistoricalContextServiceImpl;
import com.historytalk.service.historicalContext.strategy.DocumentProcessorFactory;
import com.historytalk.service.localcontent.LocalContentServiceImpl;
import com.historytalk.service.media.DirectBinaryUploadStrategy;
import com.historytalk.service.payment.FeatureAccessService;
import com.historytalk.service.quiz.QuestionDataValidator;
import com.historytalk.service.quiz.QuizServiceImpl;
import com.historytalk.service.quiz.csv.QuizCsvFileReader;
import com.historytalk.service.quiz.csv.QuizCsvRowParser;
import com.historytalk.service.trash.TrashServiceImpl;
import com.historytalk.service.user.UserAvatarServiceImpl;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.util.ReflectionTestUtils;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

import java.nio.charset.StandardCharsets;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class SaasMultiTenantHardeningTest {

    @Mock private HistoricalContextRepository contextRepository;
    @Mock private CharacterRepository characterRepository;
    @Mock private UserRepository userRepository;
    @Mock private DocumentRepository documentRepository;
    @Mock private SchoolRepository schoolRepository;
    @Mock private ClassroomRepository classroomRepository;
    @Mock private ClassStudentRepository classStudentRepository;
    @Mock private ClassLocalContentRepository classLocalContentRepository;
    @Mock private LocalContextRepository localContextRepository;
    @Mock private LocalCharacterRepository localCharacterRepository;
    @Mock private QuizRepository quizRepository;
    @Mock private QuestionRepository questionRepository;
    @Mock private QuizSessionRepository quizSessionRepository;
    @Mock private QuizAnswerDetailRepository quizAnswerDetailRepository;
    @Mock private QuizQuestionRepository quizQuestionRepository;
    @Mock private ChatSessionRepository chatSessionRepository;
    @Mock private AiServiceClient aiServiceClient;
    @Mock private SupabaseDocumentStorageService supabaseDocumentStorageService;
    @Mock private DocumentProcessorFactory documentProcessorFactory;
    @Mock private ContextCascadeSoftDeleter contextCascadeSoftDeleter;
    @Mock private ContextCascadeRestorer contextCascadeRestorer;
    @Mock private PasswordEncoder passwordEncoder;
    @Mock private DirectBinaryUploadStrategy directBinaryUploadStrategy;
    @Mock private FeatureAccessService featureAccessService;

    private final ObjectMapper objectMapper = new ObjectMapper();

    @AfterEach
    void tearDown() {
        SecurityContextHolder.clearContext();
    }

    private void loginAs(UUID uid, String role) {
        AuthenticatedPrincipal principal = new AuthenticatedPrincipal("user@test.vn", uid.toString(), role);
        SecurityContextHolder.getContext().setAuthentication(
                new UsernamePasswordAuthenticationToken(principal, null, List.of(new SimpleGrantedAuthority("ROLE_" + role))));
    }

    @Test
    void globalContextCreateChecksGlobalScopeOnlyAndBlocksEditingLocalContext() {
        School schoolA = School.builder().id(UUID.randomUUID()).name("A").schoolCode("SCHA").build();
        User contentAdmin = User.builder().uid(UUID.randomUUID()).userName("admin").role(UserRole.CONTENT_ADMIN).build();
        ContentAccessPolicy policy = new ContentAccessPolicy(userRepository, contextRepository, characterRepository);
        HistoricalContextServiceImpl service = new HistoricalContextServiceImpl(
                contextRepository, userRepository, documentRepository, contextCascadeSoftDeleter,
                objectMapper, supabaseDocumentStorageService, policy, aiServiceClient, contextCascadeRestorer,
                featureAccessService);

        CreateHistoricalContextRequest createReq = new CreateHistoricalContextRequest();
        createReq.setName("Trận Bạch Đằng");
        createReq.setDescription("Mô tả");
        createReq.setEra(EventEra.MEDIEVAL);
        createReq.setCategory(EventCategory.WAR);
        createReq.setYear(938);

        when(contextRepository.existsByNameIgnoreCaseAndSchoolIsNullAndDeletedAtIsNull("Trận Bạch Đằng")).thenReturn(false);
        when(userRepository.findById(contentAdmin.getUid())).thenReturn(Optional.of(contentAdmin));
        when(contextRepository.save(any(HistoricalContext.class))).thenAnswer(inv -> {
            HistoricalContext hc = inv.getArgument(0);
            hc.setContextId(UUID.randomUUID());
            return hc;
        });

        var created = service.createContext(createReq, contentAdmin.getUid().toString());
        assertThat(created.getName()).isEqualTo("Trận Bạch Đằng");
        verify(contextRepository).existsByNameIgnoreCaseAndSchoolIsNullAndDeletedAtIsNull("Trận Bạch Đằng");

        HistoricalContext localContext = HistoricalContext.builder()
                .contextId(UUID.randomUUID()).name("Local A").school(schoolA).createdBy(contentAdmin).build();
        when(contextRepository.findById(localContext.getContextId())).thenReturn(Optional.of(localContext));

        assertThatThrownBy(() -> service.updateContext(
                localContext.getContextId().toString(), new UpdateHistoricalContextRequest(),
                contentAdmin.getUid().toString(), "CONTENT_ADMIN"))
                .isInstanceOf(ForbiddenException.class);
        assertThatThrownBy(() -> service.softDeleteContext(
                localContext.getContextId().toString(), contentAdmin.getUid().toString(), "CONTENT_ADMIN"))
                .isInstanceOf(ForbiddenException.class);
    }

    @Test
    void teacherCannotCreateDocumentOnGlobalOrOtherSchoolContextOrCharacter() {
        School schoolA = School.builder().id(UUID.randomUUID()).name("A").schoolCode("A").build();
        User teacherA = User.builder().uid(UUID.randomUUID()).role(UserRole.TEACHER).school(schoolA).build();
        HistoricalContext globalCtx = HistoricalContext.builder().contextId(UUID.randomUUID()).name("Global").build();
        Character globalChar = Character.builder().characterId(UUID.randomUUID()).name("GlobalChar").build();

        when(contextRepository.findById(globalCtx.getContextId())).thenReturn(Optional.of(globalCtx));
        when(characterRepository.findById(globalChar.getCharacterId())).thenReturn(Optional.of(globalChar));
        when(userRepository.findById(teacherA.getUid())).thenReturn(Optional.of(teacherA));

        ContentAccessPolicy policy = new ContentAccessPolicy(userRepository, contextRepository, characterRepository);
        HistoricalContextDocumentServiceImpl ctxDocService = new HistoricalContextDocumentServiceImpl(
                documentRepository, contextRepository, userRepository, documentProcessorFactory,
                aiServiceClient, supabaseDocumentStorageService, policy);
        CharacterDocumentServiceImpl charDocService = new CharacterDocumentServiceImpl(
                documentRepository, characterRepository, userRepository, documentProcessorFactory,
                aiServiceClient, supabaseDocumentStorageService, policy);

        CreateHistoricalContextDocumentRequest ctxReq = new CreateHistoricalContextDocumentRequest();
        ctxReq.setContextId(globalCtx.getContextId().toString());
        ctxReq.setTitle("Injected");
        ctxReq.setContent("Bad content");

        CreateCharacterDocumentRequest charReq = new CreateCharacterDocumentRequest();
        charReq.setCharacterId(globalChar.getCharacterId().toString());
        charReq.setTitle("Injected");
        charReq.setContent("Bad content");

        assertThatThrownBy(() -> ctxDocService.createDocument(ctxReq, teacherA.getUid().toString()))
                .isInstanceOf(ForbiddenException.class);
        assertThatThrownBy(() -> charDocService.createDocument(charReq, teacherA.getUid().toString()))
                .isInstanceOf(ForbiddenException.class);
        verify(documentRepository, never()).save(any());
        verify(aiServiceClient, never()).processDocumentAsync(anyString(), anyString(), anyString());
    }

    @Test
    void localCharacterCreateRejectsContextOfAnotherSchool() {
        School schoolA = School.builder().id(UUID.randomUUID()).name("A").localHistoryPolicyAccepted(true).build();
        School schoolB = School.builder().id(UUID.randomUUID()).name("B").localHistoryPolicyAccepted(true).build();
        User teacherA = User.builder().uid(UUID.randomUUID()).role(UserRole.TEACHER).school(schoolA).build();
        HistoricalContext contextB = HistoricalContext.builder().contextId(UUID.randomUUID()).name("Ctx B").school(schoolB).build();

        LocalContentServiceImpl service = new LocalContentServiceImpl(
                localContextRepository, localCharacterRepository, userRepository, schoolRepository,
                documentRepository, aiServiceClient, classLocalContentRepository, objectMapper,
                documentProcessorFactory, quizRepository, questionRepository, null,
                classStudentRepository, classroomRepository, null, contextCascadeSoftDeleter, contextCascadeRestorer);

        when(schoolRepository.findById(schoolA.getId())).thenReturn(Optional.of(schoolA));
        when(userRepository.findById(teacherA.getUid())).thenReturn(Optional.of(teacherA));
        when(localContextRepository.findByIdAndSchool(contextB.getContextId(), schoolA.getId())).thenReturn(Optional.empty());
        when(localContextRepository.findById(contextB.getContextId())).thenReturn(Optional.of(contextB));

        CreateLocalCharacterRequest req = new CreateLocalCharacterRequest();
        req.setName("Nhân vật A");
        req.setBackground("Tiểu sử");
        req.setContextIds(List.of(contextB.getContextId().toString()));

        assertThatThrownBy(() -> service.createLocalCharacter(req, new UserPrincipal(teacherA)))
                .isInstanceOf(ForbiddenException.class);
        verify(localCharacterRepository, never()).save(any());
    }

    @Test
    void createQuizAssignsSchoolIdToInlineQuestions() throws Exception {
        School schoolA = School.builder().id(UUID.randomUUID()).name("A").build();
        User teacherA = User.builder().uid(UUID.randomUUID()).role(UserRole.TEACHER).school(schoolA).build();
        HistoricalContext localCtx = HistoricalContext.builder()
                .contextId(UUID.randomUUID()).name("Local A").school(schoolA).isPublished(true).build();
        loginAs(teacherA.getUid(), "TEACHER");

        QuizServiceImpl quizService = new QuizServiceImpl(
                quizRepository, questionRepository, quizSessionRepository, quizAnswerDetailRepository,
                userRepository, contextRepository, objectMapper, mock(GamificationService.class),
                quizQuestionRepository, new QuestionDataValidator(objectMapper),
                mock(QuizCsvFileReader.class), mock(QuizCsvRowParser.class));

        when(userRepository.findById(teacherA.getUid())).thenReturn(Optional.of(teacherA));
        when(contextRepository.findById(localCtx.getContextId())).thenReturn(Optional.of(localCtx));
        when(quizRepository.existsActiveByTitleInScope("Quiz A", schoolA.getId())).thenReturn(false);
        when(quizRepository.save(any(Quiz.class))).thenAnswer(inv -> {
            Quiz q = inv.getArgument(0);
            q.setQuizId(UUID.randomUUID());
            return q;
        });
        when(questionRepository.save(any(Question.class))).thenAnswer(inv -> {
            Question q = inv.getArgument(0);
            q.setQuestionId(UUID.randomUUID());
            return q;
        });
        when(questionRepository.findActiveByQuizId(any())).thenReturn(List.of());

        QuestionRequest qr = new QuestionRequest();
        qr.setContent("Câu hỏi 1?");
        qr.setQuestionType(QuestionType.MULTIPLE_CHOICE);
        qr.setDifficulty(QuestionDifficulty.EASY);
        qr.setQuestionData(objectMapper.readTree(
                "{\"options\":[{\"id\":\"a\",\"text\":\"A\"},{\"id\":\"b\",\"text\":\"B\"}],\"correctOptionIds\":[\"a\"]}"));

        CreateQuizRequest req = new CreateQuizRequest();
        req.setTitle("Quiz A");
        req.setContextId(localCtx.getContextId().toString());
        req.setQuestions(List.of(qr));

        quizService.createQuiz(req, teacherA.getUid());

        ArgumentCaptor<Question> savedQuestion = ArgumentCaptor.forClass(Question.class);
        verify(questionRepository).save(savedQuestion.capture());
        assertThat(savedQuestion.getValue().getSchool()).isNotNull();
        assertThat(savedQuestion.getValue().getSchool().getId()).isEqualTo(schoolA.getId());
    }

    @Test
    void getContextsOfCharacterHidesOtherSchoolsLocalCharacter() {
        School schoolB = School.builder().id(UUID.randomUUID()).name("B").build();
        HistoricalContext ctxB = HistoricalContext.builder().contextId(UUID.randomUUID()).name("Secret B").school(schoolB).isPublished(true).build();
        Character charB = Character.builder().characterId(UUID.randomUUID()).name("Char B").school(schoolB)
                .isPublished(true).historicalContexts(Set.of(ctxB)).build();

        ContentAccessPolicy policy = new ContentAccessPolicy(userRepository, contextRepository, characterRepository);
        CharacterServiceImpl service = new CharacterServiceImpl(
                characterRepository, contextRepository, userRepository, documentRepository, policy);

        when(characterRepository.findById(charB.getCharacterId())).thenReturn(Optional.of(charB));

        assertThatThrownBy(() -> service.getContextsOfCharacter(charB.getCharacterId().toString(), "USER"))
                .isInstanceOf(ResourceNotFoundException.class);
    }

    @Test
    void systemTrashIgnoresSchoolLocalContent() {
        School schoolA = School.builder().id(UUID.randomUUID()).name("A").build();
        LocalDateTime now = LocalDateTime.now(ZoneOffset.UTC);
        HistoricalContext localCtx = HistoricalContext.builder().contextId(UUID.randomUUID()).school(schoolA).deletedAt(now).build();
        Character localChar = Character.builder().characterId(UUID.randomUUID()).school(schoolA).deletedAt(now).build();
        Quiz localQuiz = Quiz.builder().quizId(UUID.randomUUID()).historicalContext(localCtx).deletedAt(now).build();

        TrashServiceImpl trashService = new TrashServiceImpl(
                characterRepository, contextRepository, quizRepository, documentRepository,
                chatSessionRepository, supabaseDocumentStorageService, aiServiceClient, contextCascadeRestorer);

        when(contextRepository.findById(localCtx.getContextId())).thenReturn(Optional.of(localCtx));
        when(characterRepository.findById(localChar.getCharacterId())).thenReturn(Optional.of(localChar));
        when(quizRepository.findById(localQuiz.getQuizId())).thenReturn(Optional.of(localQuiz));

        BulkTrashActionResponse ctxRes = trashService.restoreContexts(List.of(localCtx.getContextId().toString()));
        BulkTrashActionResponse charRes = trashService.hardDeleteCharacters(List.of(localChar.getCharacterId().toString()));
        BulkTrashActionResponse quizRes = trashService.hardDeleteQuizzes(List.of(localQuiz.getQuizId().toString()));

        assertThat(ctxRes.getSucceeded()).isZero();
        assertThat(charRes.getSucceeded()).isZero();
        assertThat(quizRes.getSucceeded()).isZero();
        verify(characterRepository, never()).delete(any());
        verify(quizRepository, never()).delete(any());
    }

    @Test
    void aiAuthoringBlocksCrossSchoolCharactersAndForeignJobCancellation() throws Exception {
        School schoolA = School.builder().id(UUID.randomUUID()).name("A").build();
        School schoolB = School.builder().id(UUID.randomUUID()).name("B").build();
        User teacherA = User.builder().uid(UUID.randomUUID()).role(UserRole.TEACHER).school(schoolA).build();
        User teacherB = User.builder().uid(UUID.randomUUID()).role(UserRole.TEACHER).school(schoolB).build();
        HistoricalContext ctxA = HistoricalContext.builder().contextId(UUID.randomUUID()).name("Ctx A").school(schoolA).build();
        Character charB = Character.builder().characterId(UUID.randomUUID()).name("Char B").school(schoolB).build();

        AiAuthoringServiceImpl service = new AiAuthoringServiceImpl(
                aiServiceClient, contextRepository, characterRepository, userRepository,
                objectMapper, new TransactionTemplate(mock(PlatformTransactionManager.class)),
                mock(com.historytalk.service.school.token.DailyTokenAllowanceService.class),
                mock(com.historytalk.service.chat.ChatTokenCharger.class),
                new ContentAccessPolicy(userRepository, contextRepository, characterRepository));

        loginAs(teacherA.getUid(), "TEACHER");
        when(contextRepository.findById(ctxA.getContextId())).thenReturn(Optional.of(ctxA));
        when(userRepository.findById(teacherA.getUid())).thenReturn(Optional.of(teacherA));
        when(characterRepository.findAllById(any())).thenReturn(List.of(charB));

        ObjectNode req = (ObjectNode) objectMapper.readTree(
                "{\"contextId\":\"" + ctxA.getContextId() + "\",\"characterIds\":[\"" + charB.getCharacterId() + "\"]}");
        assertThatThrownBy(() -> service.generateStory(req))
                .isInstanceOf(ResourceNotFoundException.class);

        // Track a job created by teacherA, then verify teacherB cannot read or cancel it
        String validJobId = "0123456789abcdef0123456789abcdef";
        when(aiServiceClient.forwardAuthoring(eq("POST"), eq("/v1/ai/battle-map/locate-anchors"), anyString()))
                .thenReturn(new AiServiceClient.AuthoringResponse(200, "{\"jobId\":\"" + validJobId + "\"}"));
        service.locateAnchors(objectMapper.createObjectNode());

        loginAs(teacherB.getUid(), "TEACHER");
        assertThatThrownBy(() -> service.cancelJob(validJobId))
                .isInstanceOf(ForbiddenException.class);
        verify(aiServiceClient, never()).forwardAuthoring(eq("DELETE"), anyString(), any());
    }

    @Test
    void contentAccessPolicyEnforcesClassOnlyVisibility() {
        School schoolA = School.builder().id(UUID.randomUUID()).name("A").build();
        UUID class10A = UUID.randomUUID();
        UUID class10B = UUID.randomUUID();
        User author = User.builder().uid(UUID.randomUUID()).role(UserRole.TEACHER).school(schoolA).build();
        User student10A = User.builder().uid(UUID.randomUUID()).role(UserRole.SCHOOL_STUDENT).school(schoolA).build();
        User student10B = User.builder().uid(UUID.randomUUID()).role(UserRole.SCHOOL_STUDENT).school(schoolA).build();
        HistoricalContext classOnlyCtx = HistoricalContext.builder()
                .contextId(UUID.randomUUID()).name("Class 10A only").school(schoolA)
                .contentScope(ContentScope.CLASS_ONLY).isPublished(true).createdBy(author).build();

        ContentAccessPolicy policy = new ContentAccessPolicy(userRepository, contextRepository, characterRepository);
        ReflectionTestUtils.setField(policy, "classLocalContentRepository", classLocalContentRepository);
        ReflectionTestUtils.setField(policy, "classStudentRepository", classStudentRepository);

        when(classLocalContentRepository.findClassIdsByEntityIdAndEntityType(classOnlyCtx.getContextId(), EntityType.CONTEXT))
                .thenReturn(List.of(class10A));
        when(userRepository.findById(student10A.getUid())).thenReturn(Optional.of(student10A));
        when(userRepository.findById(student10B.getUid())).thenReturn(Optional.of(student10B));
        when(classStudentRepository.findActiveClassroomsByStudentUid(student10A.getUid()))
                .thenReturn(List.of(Classroom.builder().id(class10A).build()));
        when(classStudentRepository.findActiveClassroomsByStudentUid(student10B.getUid()))
                .thenReturn(List.of(Classroom.builder().id(class10B).build()));

        loginAs(student10B.getUid(), "SCHOOL_STUDENT");
        assertThat(policy.canView(classOnlyCtx, "SCHOOL_STUDENT")).isFalse();

        loginAs(student10A.getUid(), "SCHOOL_STUDENT");
        assertThat(policy.canView(classOnlyCtx, "SCHOOL_STUDENT")).isTrue();
    }

    @Test
    void classroomImportSkipsCollidingSoftDeletedUserName() {
        School school = School.builder().id(UUID.randomUUID()).schoolCode("CVA").name("CVA")
                .defaultDailyStudentQuota(1000).unallocatedTokenQuota(50000).build();
        Classroom classroom = Classroom.builder().id(UUID.randomUUID()).school(school)
                .className("10A1").classCode("CVA-10A1-2026").academicYear(2026).status("ACTIVE").build();
        ClassroomImportProcessor processor = new ClassroomImportProcessor(
                userRepository, schoolRepository, passwordEncoder, classroomRepository, classStudentRepository);

        String csv = "student_code,full_name,email,dob,gender,phone_number,password,additional_token\n"
                + ",Nguyễn Văn Mới,,2010-01-01,MALE,,,0\n";
        MockMultipartFile file = new MockMultipartFile("file", "students.csv", "text/csv", csv.getBytes(StandardCharsets.UTF_8));
        StudentImportContext ctx = StudentImportContext.builder().schoolId(school.getId()).classroomId(classroom.getId()).build();

        int yy = java.time.Year.now(ZoneOffset.UTC).getValue() % 100;
        String collidingCode = String.format("CVA_HS%02d00005", yy);
        String collidingUserName = "cva_hs_" + collidingCode.toLowerCase();

        when(schoolRepository.findById(school.getId())).thenReturn(Optional.of(school));
        when(classroomRepository.findByIdAndSchoolIdAndDeletedAtIsNull(classroom.getId(), school.getId())).thenReturn(Optional.of(classroom));
        when(userRepository.countBySchoolIdAndRole(school.getId(), UserRole.SCHOOL_STUDENT)).thenReturn(4L);
        when(userRepository.existsBySchoolIdAndStudentCodeIgnoreCase(eq(school.getId()), anyString())).thenReturn(false);
        when(userRepository.existsByUserNameIgnoreCase(collidingUserName)).thenReturn(true);
        when(userRepository.existsByUserNameIgnoreCase(org.mockito.AdditionalMatchers.not(eq(collidingUserName)))).thenReturn(false);
        when(userRepository.existsByEmailIgnoreCase(anyString())).thenReturn(false);
        when(passwordEncoder.encode(anyString())).thenReturn("encoded");
        when(userRepository.save(any(User.class))).thenAnswer(inv -> {
            User u = inv.getArgument(0);
            u.setUid(UUID.randomUUID());
            return u;
        });

        StudentImportResultDto result = processor.processImport(file, ctx);

        assertThat(result.getSuccessCount()).isEqualTo(1);
        assertThat(result.getSuccessfulAccounts().get(0).getUserName()).isNotEqualTo(collidingUserName);
        assertThat(result.getSuccessfulAccounts().get(0).getStudentCode()).endsWith("00006");
    }

    @Test
    void avatarViewUrlBlocksCrossSchoolCaller() {
        School schoolA = School.builder().id(UUID.randomUUID()).name("A").build();
        School schoolB = School.builder().id(UUID.randomUUID()).name("B").build();
        User studentA = User.builder().uid(UUID.randomUUID()).role(UserRole.SCHOOL_STUDENT)
                .school(schoolA).avatarUrl("users/a/avatar.png").build();
        User teacherB = User.builder().uid(UUID.randomUUID()).role(UserRole.TEACHER).school(schoolB).build();
        User teacherA = User.builder().uid(UUID.randomUUID()).role(UserRole.TEACHER).school(schoolA).build();

        UserAvatarServiceImpl avatarService = new UserAvatarServiceImpl(
                userRepository, supabaseDocumentStorageService, directBinaryUploadStrategy);

        when(userRepository.findById(studentA.getUid())).thenReturn(Optional.of(studentA));
        when(userRepository.findById(teacherB.getUid())).thenReturn(Optional.of(teacherB));
        when(userRepository.findById(teacherA.getUid())).thenReturn(Optional.of(teacherA));
        when(supabaseDocumentStorageService.createSignedUrl("users/a/avatar.png", 3600L))
                .thenReturn("https://signed/avatar.png");

        loginAs(teacherB.getUid(), "TEACHER");
        assertThatThrownBy(() -> avatarService.generateAvatarViewUrl(
                studentA.getUid().toString(), teacherB.getUid().toString()))
                .isInstanceOf(ForbiddenException.class);

        loginAs(teacherA.getUid(), "TEACHER");
        assertThat(avatarService.generateAvatarViewUrl(
                studentA.getUid().toString(), teacherA.getUid().toString()).getViewUrl())
                .isEqualTo("https://signed/avatar.png");
    }
}
