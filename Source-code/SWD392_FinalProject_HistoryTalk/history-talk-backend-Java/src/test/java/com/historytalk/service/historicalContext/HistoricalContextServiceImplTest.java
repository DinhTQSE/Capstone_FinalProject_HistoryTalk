package com.historytalk.service.historicalContext;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.historytalk.dto.PaginatedResponse;
import com.historytalk.dto.historicalContext.HistoricalContextResponse;
import com.historytalk.entity.historicalContext.HistoricalContext;
import com.historytalk.entity.user.User;
import com.historytalk.exception.ResourceNotFoundException;
import com.historytalk.repository.DocumentRepository;
import com.historytalk.repository.HistoricalContextRepository;
import com.historytalk.repository.UserRepository;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.data.domain.PageImpl;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Pageable;

import java.time.LocalDateTime;
import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class HistoricalContextServiceImplTest {

    @Mock
    private HistoricalContextRepository contextRepository;

    @Mock
    private UserRepository userRepository;

    @Mock
    private DocumentRepository documentRepository;

    @Mock
    private ContextCascadeSoftDeleter contextCascadeSoftDeleter;

    @Mock
    private com.historytalk.security.ContentAccessPolicy contentAccessPolicy;

    @Mock
    private ContextCascadeRestorer contextCascadeRestorer;

    @Mock
    private com.historytalk.service.payment.FeatureAccessService featureAccessService;

    @org.mockito.Spy
    private com.fasterxml.jackson.databind.ObjectMapper objectMapper = new com.fasterxml.jackson.databind.ObjectMapper();

    @InjectMocks
    private HistoricalContextServiceImpl historicalContextService;

    @Test
    void getAllContextsExcludesDeletedRecordsForStaff() {
        HistoricalContext context = activeContext();
        Pageable pageable = PageRequest.of(0, 10);

        when(contextRepository.findAllWithSearch(eq("dynasty"), any(), any(), eq(true), eq(false), eq(pageable)))
                .thenReturn(new PageImpl<>(List.of(context), pageable, 1));

        PaginatedResponse<HistoricalContextResponse> response =
                historicalContextService.getAllContexts("dynasty", null, null, pageable, "CONTENT_ADMIN");

        assertThat(response.getContent()).hasSize(1);
        ArgumentCaptor<Boolean> includeDeletedCaptor = ArgumentCaptor.forClass(Boolean.class);
        verify(contextRepository).findAllWithSearch(eq("dynasty"), any(), any(), eq(true), includeDeletedCaptor.capture(), eq(pageable));
        assertThat(includeDeletedCaptor.getValue()).isFalse();
    }

    @Test
    void getAllContextsSimpleExcludesDeletedRecordsForStaff() {
        when(contextRepository.findAllSimple(eq("dynasty"), eq(true), eq(false)))
                .thenReturn(List.of(activeContext()));

        List<HistoricalContextResponse> response =
                historicalContextService.getAllContextsSimple("dynasty", "CONTENT_ADMIN");

        assertThat(response).hasSize(1);
        ArgumentCaptor<Boolean> includeDeletedCaptor = ArgumentCaptor.forClass(Boolean.class);
        verify(contextRepository).findAllSimple(eq("dynasty"), eq(true), includeDeletedCaptor.capture());
        assertThat(includeDeletedCaptor.getValue()).isFalse();
    }

    @Test
    void historicalContextResponseJsonDoesNotExposeDeletedAt() throws Exception {
        HistoricalContextResponse response = HistoricalContextResponse.builder()
                .contextId(UUID.randomUUID().toString())
                .name("Tran Dynasty")
                .build();

        String json = new ObjectMapper().writeValueAsString(response);

        assertThat(json).doesNotContain("deletedAt");
    }

    @Test
    void getContextByIdRejectsOutsiderWhenContextBelongsToSchool() {
        UUID schoolId = UUID.randomUUID();
        com.historytalk.entity.school.School school = com.historytalk.entity.school.School.builder()
                .id(schoolId)
                .name("Test High School")
                .schoolCode("THS")
                .build();

        HistoricalContext context = activeContext();
        context.setSchool(school);

        when(contextRepository.findById(context.getContextId())).thenReturn(java.util.Optional.of(context));
        when(contentAccessPolicy.canView(context, "USER")).thenReturn(false);

        org.assertj.core.api.Assertions.assertThatThrownBy(() ->
                historicalContextService.getContextById(context.getContextId().toString(), "USER"))
                .isInstanceOf(com.historytalk.exception.ResourceNotFoundException.class);
    }

    @Test
    void softDeleteContext_delegatesChildrenWithContextMicrosecondTimestamp() {
        HistoricalContext context = activeContext();
        when(contextRepository.findById(context.getContextId())).thenReturn(java.util.Optional.of(context));

        historicalContextService.softDeleteContext(
                context.getContextId().toString(), UUID.randomUUID().toString(), "CONTENT_ADMIN");

        ArgumentCaptor<LocalDateTime> ts = ArgumentCaptor.forClass(LocalDateTime.class);
        verify(contextCascadeSoftDeleter).softDeleteChildren(eq(context), ts.capture());
        assertThat(ts.getValue()).isEqualTo(context.getDeletedAt());
        assertThat(ts.getValue().getNano() % 1_000).isZero();
    }

    @Test
    void restoreContext_restoresChildrenWithContextTimestamp() {
        LocalDateTime t = LocalDateTime.of(2026, 11, 28, 10, 0, 0, 123_456_000);
        HistoricalContext context = activeContext();
        context.setDeletedAt(t);
        UUID uuid = context.getContextId();
        when(contextRepository.findById(uuid)).thenReturn(java.util.Optional.of(context));
        when(contextRepository.restoreById(uuid)).thenReturn(1);
        when(documentRepository.findByEntityIdAndEntityType(uuid, com.historytalk.entity.enums.EntityType.CONTEXT))
                .thenReturn(List.of());

        historicalContextService.restoreContext(uuid.toString());

        verify(contextCascadeRestorer).restoreChildren(uuid, t);
    }

    @Test
    void restoreContext_notTrashed_throwsAndRestoresNothing() {
        HistoricalContext context = activeContext();
        UUID uuid = context.getContextId();
        when(contextRepository.findById(uuid)).thenReturn(java.util.Optional.of(context));
        when(contextRepository.restoreById(uuid)).thenReturn(0);

        assertThatThrownBy(() -> historicalContextService.restoreContext(uuid.toString()))
                .isInstanceOf(ResourceNotFoundException.class);
        verifyNoInteractions(contextCascadeRestorer);
    }

    @Test
    void contextHidesVideoWithoutFeature() {
        HistoricalContext context = activeContext();
        context.setVideoUrl("https://cdn/video.mp4");
        context.setStoryScript("{\"version\":1,\"status\":\"published\"}");
        UUID uid = signIn();
        when(contentAccessPolicy.canView(any(HistoricalContext.class), any())).thenReturn(true);
        when(contextRepository.findById(context.getContextId())).thenReturn(java.util.Optional.of(context));
        when(featureAccessService.featuresOf(uid)).thenReturn(java.util.Set.of(com.historytalk.entity.enums.FeatureCode.VISUAL_NOVEL));

        HistoricalContextResponse response =
                historicalContextService.getContextById(context.getContextId().toString(), "CUSTOMER");

        assertThat(response.getVideoUrl()).isNull();
        assertThat(response.getStoryScript()).isNotNull();
        assertThat(context.getVideoUrl()).isEqualTo("https://cdn/video.mp4");
    }

    @Test
    void contextHidesStoryWithoutVisualNovel() {
        HistoricalContext context = activeContext();
        context.setVideoUrl("https://cdn/video.mp4");
        context.setStoryScript("{\"version\":1,\"status\":\"published\"}");
        UUID uid = signIn();
        when(contentAccessPolicy.canView(any(HistoricalContext.class), any())).thenReturn(true);
        when(contextRepository.findById(context.getContextId())).thenReturn(java.util.Optional.of(context));
        when(featureAccessService.featuresOf(uid)).thenReturn(java.util.Set.of(com.historytalk.entity.enums.FeatureCode.VIDEO));

        HistoricalContextResponse response =
                historicalContextService.getContextById(context.getContextId().toString(), "CUSTOMER");

        assertThat(response.getStoryScript()).isNull();
        assertThat(response.getVideoUrl()).isEqualTo("https://cdn/video.mp4");
    }

    @Test
    void contextListHidesLockedFieldsForCustomer() {
        HistoricalContext context = activeContext();
        context.setVideoUrl("https://cdn/video.mp4");
        UUID uid = signIn();
        when(contextRepository.findAllSimple(any(), eq(false), eq(false))).thenReturn(List.of(context));
        when(featureAccessService.featuresOf(uid)).thenReturn(java.util.Set.of());

        List<HistoricalContextResponse> list = historicalContextService.getAllContextsSimple(null, "CUSTOMER");

        assertThat(list.get(0).getVideoUrl()).isNull();
    }

    @Test
    void anonymousCallerKeepsVideoAndStoryButNotBattleMap() {
        org.springframework.security.core.context.SecurityContextHolder.clearContext();
        HistoricalContext context = activeContext();
        context.setVideoUrl("https://cdn/video.mp4");
        context.setBattleMap("{\"units\":[]}");
        when(contentAccessPolicy.canView(any(HistoricalContext.class), any())).thenReturn(true);
        when(contextRepository.findById(context.getContextId())).thenReturn(java.util.Optional.of(context));

        HistoricalContextResponse response = historicalContextService.getContextById(context.getContextId().toString(), null);

        assertThat(response.getVideoUrl()).isEqualTo("https://cdn/video.mp4");
        assertThat(response.getBattleMap()).isNull();
        verifyNoInteractions(featureAccessService);
    }

    @Test
    void contextHidesBattleMapWithoutMap() {
        HistoricalContext context = activeContext();
        context.setBattleMap("{\"units\":[]}");
        UUID uid = signIn();
        when(contentAccessPolicy.canView(any(HistoricalContext.class), any())).thenReturn(true);
        when(contextRepository.findById(context.getContextId())).thenReturn(java.util.Optional.of(context));
        when(featureAccessService.featuresOf(uid)).thenReturn(java.util.Set.of(com.historytalk.entity.enums.FeatureCode.VIDEO));

        HistoricalContextResponse response =
                historicalContextService.getContextById(context.getContextId().toString(), "CUSTOMER");

        assertThat(response.getBattleMap()).isNull();
        assertThat(context.getBattleMap()).isNotNull();
    }

    @Test
    void contextKeepsBattleMapWithMap() {
        HistoricalContext context = activeContext();
        context.setBattleMap("{\"units\":[]}");
        UUID uid = signIn();
        when(contentAccessPolicy.canView(any(HistoricalContext.class), any())).thenReturn(true);
        when(contextRepository.findById(context.getContextId())).thenReturn(java.util.Optional.of(context));
        when(featureAccessService.featuresOf(uid)).thenReturn(java.util.Set.of(com.historytalk.entity.enums.FeatureCode.MAP));

        HistoricalContextResponse response =
                historicalContextService.getContextById(context.getContextId().toString(), "CUSTOMER");

        assertThat(response.getBattleMap()).isNotNull();
    }

    @org.junit.jupiter.api.AfterEach
    void clearAuth() {
        org.springframework.security.core.context.SecurityContextHolder.clearContext();
    }

    private UUID signIn() {
        UUID uid = UUID.randomUUID();
        org.springframework.security.core.context.SecurityContextHolder.getContext().setAuthentication(
                new org.springframework.security.authentication.TestingAuthenticationToken(uid.toString(), "x"));
        return uid;
    }

    private HistoricalContext activeContext() {
        User creator = User.builder()
                .uid(UUID.randomUUID())
                .userName("staff")
                .build();
        return HistoricalContext.builder()
                .contextId(UUID.randomUUID())
                .name("Tran Dynasty")
                .description("Historical context description")
                .isPublished(true)
                .createdBy(creator)
                .build();
    }
}
