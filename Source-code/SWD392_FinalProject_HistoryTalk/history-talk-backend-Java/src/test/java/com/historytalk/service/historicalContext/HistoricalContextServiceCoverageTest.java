package com.historytalk.service.historicalContext;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.historytalk.dto.PaginatedResponse;
import com.historytalk.dto.historicalContext.CreateHistoricalContextRequest;
import com.historytalk.dto.historicalContext.HistoricalContextResponse;
import com.historytalk.dto.historicalContext.UpdateHistoricalContextRequest;
import com.historytalk.entity.document.Document;
import com.historytalk.entity.enums.ContentStatus;
import com.historytalk.entity.enums.EntityType;
import com.historytalk.entity.enums.EventCategory;
import com.historytalk.entity.enums.EventEra;
import com.historytalk.entity.enums.UserRole;
import com.historytalk.entity.historicalContext.HistoricalContext;
import com.historytalk.entity.school.School;
import com.historytalk.entity.user.User;
import com.historytalk.exception.ForbiddenException;
import com.historytalk.exception.InvalidRequestException;
import com.historytalk.exception.ResourceNotFoundException;
import com.historytalk.repository.DocumentRepository;
import com.historytalk.repository.HistoricalContextRepository;
import com.historytalk.repository.UserRepository;
import com.historytalk.security.ContentAccessPolicy;
import com.historytalk.service.chat.AiServiceClient;
import com.historytalk.service.document.SupabaseDocumentStorageService;
import com.historytalk.service.payment.FeatureAccessService;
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
import org.springframework.data.domain.PageRequest;
import org.springframework.security.core.context.SecurityContextHolder;

import java.time.LocalDateTime;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
@MockitoSettings(strictness = Strictness.LENIENT)
class HistoricalContextServiceCoverageTest {

    @Mock
    private HistoricalContextRepository contextRepository;

    @Mock
    private UserRepository userRepository;

    @Mock
    private DocumentRepository documentRepository;

    @Mock
    private ContextCascadeSoftDeleter contextCascadeSoftDeleter;

    @Spy
    private ObjectMapper objectMapper = new ObjectMapper();

    @Mock
    private SupabaseDocumentStorageService supabaseDocumentStorageService;

    @Mock
    private ContentAccessPolicy contentAccessPolicy;

    @Mock
    private AiServiceClient aiServiceClient;

    @Mock
    private ContextCascadeRestorer contextCascadeRestorer;

    @Mock
    private FeatureAccessService featureAccessService;

    @InjectMocks
    private HistoricalContextServiceImpl service;

    private UUID staffId;
    private UUID contextId;
    private User staffUser;
    private HistoricalContext globalContext;

    @BeforeEach
    void setUp() {
        SecurityContextHolder.clearContext();
        staffId = UUID.randomUUID();
        contextId = UUID.randomUUID();
        staffUser = User.builder()
                .uid(staffId)
                .userName("staff_user")
                .role(UserRole.CONTENT_ADMIN)
                .build();
        globalContext = HistoricalContext.builder()
                .contextId(contextId)
                .name("Chien thang Bach Dang")
                .description("Tran danh tren song Bach Dang")
                .era(EventEra.MEDIEVAL)
                .category(EventCategory.WAR)
                .year(938)
                .startYear(938)
                .endYear(938)
                .isBC(false)
                .location("Hai Phong")
                .imageUrl("https://cdn/bd.png")
                .isPublished(true)
                .createdBy(staffUser)
                .build();
    }

    @AfterEach
    void tearDown() {
        SecurityContextHolder.clearContext();
    }

    private Map<String, Object> validBattleMap() {
        Map<String, Object> map = new LinkedHashMap<>();
        map.put("version", 1);
        map.put("mode", "custom");
        map.put("imageUrl", "https://cdn/map.png");
        map.put("imageSource", "Wikipedia");
        map.put("symbols", List.of(Map.of("type", "arrow", "x", 10, "y", 20)));
        return map;
    }

    // ── createContext ────────────────────────────────────────────────────────

    @Test
    void createContext_throwsOnDuplicateNameMissingUserOrNonStaff() {
        CreateHistoricalContextRequest req = CreateHistoricalContextRequest.builder()
                .name("Bach Dang")
                .description("Mo ta chi tiet boi canh")
                .era(EventEra.MEDIEVAL)
                .year(938)
                .location("Hai Phong")
                .build();

        when(contextRepository.existsByNameIgnoreCaseAndSchoolIsNullAndDeletedAtIsNull("Bach Dang")).thenReturn(true);
        assertThatThrownBy(() -> service.createContext(req, staffId.toString()))
                .isInstanceOf(InvalidRequestException.class);

        when(contextRepository.existsByNameIgnoreCaseAndSchoolIsNullAndDeletedAtIsNull("Bach Dang")).thenReturn(false);
        when(userRepository.findById(staffId)).thenReturn(Optional.empty());
        assertThatThrownBy(() -> service.createContext(req, staffId.toString()))
                .isInstanceOf(ResourceNotFoundException.class);

        User teacher = User.builder().uid(staffId).role(UserRole.TEACHER).build();
        when(userRepository.findById(staffId)).thenReturn(Optional.of(teacher));
        assertThatThrownBy(() -> service.createContext(req, staffId.toString()))
                .isInstanceOf(InvalidRequestException.class);

        User nullRole = User.builder().uid(staffId).role(null).build();
        when(userRepository.findById(staffId)).thenReturn(Optional.of(nullRole));
        assertThatThrownBy(() -> service.createContext(req, staffId.toString()))
                .isInstanceOf(InvalidRequestException.class);
    }

    @Test
    void createContext_happyPath_publishedBCAndBattleMap() {
        CreateHistoricalContextRequest req = CreateHistoricalContextRequest.builder()
                .name("Khoi nghia Hai Ba Trung")
                .description("Cuoc khoi nghia chong nha Dong Han")
                .era(EventEra.ANCIENT)
                .category(EventCategory.WAR)
                .year(40)
                .startYear(40)
                .endYear(43)
                .isBC(true)
                .location("Me Linh")
                .imageUrl("https://cdn/hbt.png")
                .videoUrl("https://cdn/hbt.mp4")
                .isPublished(true)
                .battleMap(validBattleMap())
                .build();

        when(contextRepository.existsByNameIgnoreCaseAndSchoolIsNullAndDeletedAtIsNull(req.getName())).thenReturn(false);
        when(userRepository.findById(staffId)).thenReturn(Optional.of(staffUser));
        when(contextRepository.save(any(HistoricalContext.class))).thenAnswer(inv -> {
            HistoricalContext saved = inv.getArgument(0);
            saved.setContextId(contextId);
            return saved;
        });

        HistoricalContextResponse res = service.createContext(req, staffId.toString());

        assertThat(res.getContextId()).isEqualTo(contextId.toString());
        assertThat(res.getPeriod()).isEqualTo("40\u201343");
        assertThat(res.getYearLabel()).isEqualTo("40 TCN");
        assertThat(res.getStatus()).isEqualTo(ContentStatus.ACTIVE);
        assertThat(res.getBattleMap()).isNotNull();
    }

    @Test
    void createContext_draftWhenIsPublishedNull_andAcceptsJsonStringBattleMap() {
        String battleMapJson = "{\"version\":\"1\",\"mode\":\"image\",\"imageUrl\":\"https://cdn/m.png\"}";
        CreateHistoricalContextRequest req = CreateHistoricalContextRequest.builder()
                .name("Draft Context")
                .description("Mo ta boi canh nhap")
                .era(EventEra.MODERN)
                .year(1945)
                .isBC(null)
                .isPublished(null)
                .location("Ha Noi")
                .battleMap(battleMapJson)
                .build();

        when(contextRepository.existsByNameIgnoreCaseAndSchoolIsNullAndDeletedAtIsNull(req.getName())).thenReturn(false);
        when(userRepository.findById(staffId)).thenReturn(Optional.of(staffUser));
        when(contextRepository.save(any(HistoricalContext.class))).thenAnswer(inv -> {
            HistoricalContext saved = inv.getArgument(0);
            saved.setContextId(contextId);
            return saved;
        });

        HistoricalContextResponse res = service.createContext(req, staffId.toString());

        assertThat(res.getIsPublished()).isFalse();
        assertThat(res.getStatus()).isEqualTo(ContentStatus.DRAFT);
        assertThat(res.getYearLabel()).isEqualTo("1945 SCN");
        assertThat(res.getPeriod()).isNull();
    }

    @Test
    void createContext_validatesBattleMapContract() {
        when(contextRepository.existsByNameIgnoreCaseAndSchoolIsNullAndDeletedAtIsNull(any())).thenReturn(false);
        when(userRepository.findById(staffId)).thenReturn(Optional.of(staffUser));

        // Bad version
        Map<String, Object> badVersion = validBattleMap();
        badVersion.put("version", 2);
        assertThatThrownBy(() -> service.createContext(reqWithMap(badVersion), staffId.toString()))
                .isInstanceOf(InvalidRequestException.class).hasMessageContaining("version");

        // Bad mode
        Map<String, Object> badMode = validBattleMap();
        badMode.put("mode", "3d");
        assertThatThrownBy(() -> service.createContext(reqWithMap(badMode), staffId.toString()))
                .isInstanceOf(InvalidRequestException.class).hasMessageContaining("mode");

        // Blank imageUrl
        Map<String, Object> blankImg = validBattleMap();
        blankImg.put("imageUrl", "   ");
        assertThatThrownBy(() -> service.createContext(reqWithMap(blankImg), staffId.toString()))
                .isInstanceOf(InvalidRequestException.class).hasMessageContaining("imageUrl");

        // Too long imageSource
        Map<String, Object> longSource = validBattleMap();
        longSource.put("imageSource", "a".repeat(501));
        assertThatThrownBy(() -> service.createContext(reqWithMap(longSource), staffId.toString()))
                .isInstanceOf(InvalidRequestException.class).hasMessageContaining("imageSource");

        // Invalid symbol type
        Map<String, Object> badSymbol = validBattleMap();
        badSymbol.put("symbols", List.of(Map.of("type", "spaceship")));
        assertThatThrownBy(() -> service.createContext(reqWithMap(badSymbol), staffId.toString()))
                .isInstanceOf(InvalidRequestException.class).hasMessageContaining("symbols");

        // Invalid JSON string
        assertThatThrownBy(() -> service.createContext(reqWithMap("{not-json"), staffId.toString()))
                .isInstanceOf(InvalidRequestException.class).hasMessageContaining("JSON");
    }

    private CreateHistoricalContextRequest reqWithMap(Object battleMap) {
        return CreateHistoricalContextRequest.builder()
                .name("Test Map")
                .description("Description test map")
                .era(EventEra.MEDIEVAL)
                .year(1288)
                .location("VN")
                .battleMap(battleMap)
                .build();
    }

    // ── updateContext ────────────────────────────────────────────────────────

    @Test
    void updateContext_throwsOnMissingNonStaffSchoolOwnedOrDuplicateName() {
        UpdateHistoricalContextRequest req = UpdateHistoricalContextRequest.builder().name("New Name").build();

        when(contextRepository.findById(contextId)).thenReturn(Optional.empty());
        assertThatThrownBy(() -> service.updateContext(contextId.toString(), req, staffId.toString(), "CONTENT_ADMIN"))
                .isInstanceOf(ResourceNotFoundException.class);

        when(contextRepository.findById(contextId)).thenReturn(Optional.of(globalContext));
        assertThatThrownBy(() -> service.updateContext(contextId.toString(), req, staffId.toString(), "CUSTOMER"))
                .isInstanceOf(InvalidRequestException.class);

        HistoricalContext schoolCtx = HistoricalContext.builder()
                .contextId(contextId)
                .school(School.builder().id(UUID.randomUUID()).build())
                .build();
        when(contextRepository.findById(contextId)).thenReturn(Optional.of(schoolCtx));
        assertThatThrownBy(() -> service.updateContext(contextId.toString(), req, staffId.toString(), "CONTENT_ADMIN"))
                .isInstanceOf(ForbiddenException.class);

        when(contextRepository.findById(contextId)).thenReturn(Optional.of(globalContext));
        when(contextRepository.existsByNameIgnoreCaseAndSchoolIsNullAndDeletedAtIsNullAndContextIdNot("New Name", contextId))
                .thenReturn(true);
        assertThatThrownBy(() -> service.updateContext(contextId.toString(), req, staffId.toString(), "CONTENT_ADMIN"))
                .isInstanceOf(InvalidRequestException.class);
    }

    @Test
    void updateContext_updatesAllFieldsAndClearsStoryScript() {
        UpdateHistoricalContextRequest req = UpdateHistoricalContextRequest.builder()
                .name("Updated Name")
                .description("Updated description")
                .era(EventEra.CONTEMPORARY)
                .category(EventCategory.POLITICS)
                .year(1954)
                .startYear(1953)
                .endYear(1954)
                .isBC(false)
                .location("Dien Bien Phu")
                .imageUrl("https://cdn/dbp.png")
                .videoUrl("https://cdn/dbp.mp4")
                .isPublished(false)
                .battleMap(validBattleMap())
                .build();
        req.setStoryScript(null);

        when(contextRepository.findById(contextId)).thenReturn(Optional.of(globalContext));
        when(contextRepository.existsByNameIgnoreCaseAndSchoolIsNullAndDeletedAtIsNullAndContextIdNot("Updated Name", contextId))
                .thenReturn(false);
        when(contextRepository.save(any(HistoricalContext.class))).thenAnswer(inv -> inv.getArgument(0));

        HistoricalContextResponse res = service.updateContext(contextId.toString(), req, staffId.toString(), "CONTENT_ADMIN");

        assertThat(res.getName()).isEqualTo("Updated Name");
        assertThat(res.getLocation()).isEqualTo("Dien Bien Phu");
        assertThat(res.getIsPublished()).isFalse();
        assertThat(res.getStoryScript()).isNull();
        assertThat(res.getBattleMap()).isNotNull();
    }

    // ── deleteContext, softDeleteContext, trash, permanentDelete ─────────────

    @Test
    void deleteContext_throwsOnMissingNonStaffSchoolOwned_andCleansUpOnSuccess() {
        when(contextRepository.findById(contextId)).thenReturn(Optional.empty());
        assertThatThrownBy(() -> service.deleteContext(contextId.toString(), staffId.toString(), "CONTENT_ADMIN"))
                .isInstanceOf(ResourceNotFoundException.class);

        when(contextRepository.findById(contextId)).thenReturn(Optional.of(globalContext));
        assertThatThrownBy(() -> service.deleteContext(contextId.toString(), staffId.toString(), "USER"))
                .isInstanceOf(InvalidRequestException.class);

        HistoricalContext schoolCtx = HistoricalContext.builder()
                .contextId(contextId)
                .school(School.builder().id(UUID.randomUUID()).build())
                .build();
        when(contextRepository.findById(contextId)).thenReturn(Optional.of(schoolCtx));
        assertThatThrownBy(() -> service.deleteContext(contextId.toString(), staffId.toString(), "CONTENT_ADMIN"))
                .isInstanceOf(ForbiddenException.class);

        Document doc = Document.builder().docId(UUID.randomUUID()).fileUrl("f.pdf").content("c").build();
        when(contextRepository.findById(contextId)).thenReturn(Optional.of(globalContext));
        when(documentRepository.findByEntityIdAndEntityType(contextId, EntityType.CONTEXT)).thenReturn(List.of(doc));

        service.deleteContext(contextId.toString(), staffId.toString(), "CONTENT_ADMIN");

        verify(supabaseDocumentStorageService).deleteDocumentStorageAssets("f.pdf", "c");
        verify(aiServiceClient).deleteDocumentAsync(doc.getDocId().toString());
        verify(documentRepository).delete(doc);
        verify(supabaseDocumentStorageService).safeDeleteStorageObject("https://cdn/bd.png");
        verify(contextRepository).delete(globalContext);
    }

    @Test
    void softDeleteContext_throwsOnMissingNonStaffSchoolOwned_andCascadesDocs() {
        when(contextRepository.findById(contextId)).thenReturn(Optional.empty());
        assertThatThrownBy(() -> service.softDeleteContext(contextId.toString(), staffId.toString(), "CONTENT_ADMIN"))
                .isInstanceOf(ResourceNotFoundException.class);

        when(contextRepository.findById(contextId)).thenReturn(Optional.of(globalContext));
        assertThatThrownBy(() -> service.softDeleteContext(contextId.toString(), staffId.toString(), "TEACHER"))
                .isInstanceOf(InvalidRequestException.class);

        HistoricalContext schoolCtx = HistoricalContext.builder()
                .contextId(contextId)
                .school(School.builder().id(UUID.randomUUID()).build())
                .build();
        when(contextRepository.findById(contextId)).thenReturn(Optional.of(schoolCtx));
        assertThatThrownBy(() -> service.softDeleteContext(contextId.toString(), staffId.toString(), "CONTENT_ADMIN"))
                .isInstanceOf(ForbiddenException.class);

        Document doc = Document.builder().docId(UUID.randomUUID()).build();
        when(contextRepository.findById(contextId)).thenReturn(Optional.of(globalContext));
        when(documentRepository.findByEntityIdAndEntityTypeOrderByUploadDateDesc(contextId, EntityType.CONTEXT, true))
                .thenReturn(List.of(doc));

        service.softDeleteContext(contextId.toString(), staffId.toString(), "CONTENT_ADMIN");

        assertThat(doc.getDeletedAt()).isNotNull();
        verify(contextCascadeSoftDeleter).softDeleteChildren(eq(globalContext), any());
    }

    @Test
    void getDeletedContexts_andPermanentDeleteContext_andRestoreWithDocs() {
        LocalDateTime deletedAt = LocalDateTime.now();
        globalContext.setDeletedAt(deletedAt);
        globalContext.setBattleMap("not-valid-json");
        when(contextRepository.findAllDeleted()).thenReturn(List.of(globalContext));

        List<HistoricalContextResponse> deleted = service.getDeletedContexts();
        assertThat(deleted).hasSize(1);
        assertThat(deleted.get(0).getStatus()).isEqualTo(ContentStatus.INACTIVE);
        assertThat(deleted.get(0).getBattleMap()).isEqualTo("not-valid-json");

        // restoreContext with doc
        Document doc = Document.builder().docId(UUID.randomUUID()).deletedAt(deletedAt).build();
        when(contextRepository.findById(contextId)).thenReturn(Optional.of(globalContext));
        when(contextRepository.restoreById(contextId)).thenReturn(1);
        when(documentRepository.findByEntityIdAndEntityType(contextId, EntityType.CONTEXT)).thenReturn(List.of(doc));

        service.restoreContext(contextId.toString());
        assertThat(doc.getDeletedAt()).isNull();

        // restoreContext missing
        UUID missingId = UUID.randomUUID();
        when(contextRepository.findById(missingId)).thenReturn(Optional.empty());
        assertThatThrownBy(() -> service.restoreContext(missingId.toString()))
                .isInstanceOf(ResourceNotFoundException.class);

        // permanentDeleteContext
        when(contextRepository.findById(contextId)).thenReturn(Optional.of(globalContext));
        service.permanentDeleteContext(contextId.toString());
        verify(contextRepository).deleteById(contextId);
    }

    @Test
    void getAllContexts_emptyPage_skipsFeatureGates() {
        PageRequest pageable = PageRequest.of(0, 10);
        when(contextRepository.findAllWithSearch(eq(""), any(), any(), eq(false), eq(false), eq(pageable)))
                .thenReturn(Page.empty(pageable));

        PaginatedResponse<HistoricalContextResponse> res =
                service.getAllContexts(null, null, null, pageable, "CUSTOMER");

        assertThat(res.getContent()).isEmpty();
        assertThat(res.getTotalElements()).isZero();
    }
}
