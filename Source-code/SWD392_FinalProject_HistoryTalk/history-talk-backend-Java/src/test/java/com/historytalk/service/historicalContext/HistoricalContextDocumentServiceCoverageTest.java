package com.historytalk.service.historicalContext;

import com.historytalk.dto.historicalContext.CreateHistoricalContextDocumentRequest;
import com.historytalk.dto.historicalContext.HistoricalContextDocumentResponse;
import com.historytalk.dto.historicalContext.UpdateHistoricalContextDocumentRequest;
import com.historytalk.entity.document.Document;
import com.historytalk.entity.enums.DocumentType;
import com.historytalk.entity.enums.EntityType;
import com.historytalk.entity.enums.UserRole;
import com.historytalk.entity.historicalContext.HistoricalContext;
import com.historytalk.entity.school.School;
import com.historytalk.entity.user.User;
import com.historytalk.exception.ForbiddenException;
import com.historytalk.exception.ResourceNotFoundException;
import com.historytalk.repository.DocumentRepository;
import com.historytalk.repository.HistoricalContextRepository;
import com.historytalk.repository.UserRepository;
import com.historytalk.security.ContentAccessPolicy;
import com.historytalk.service.chat.AiServiceClient;
import com.historytalk.service.document.SupabaseDocumentStorageService;
import com.historytalk.service.historicalContext.strategy.DocumentProcessorFactory;
import com.historytalk.service.historicalContext.strategy.DocumentProcessorStrategy;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.mockito.junit.jupiter.MockitoSettings;
import org.mockito.quality.Strictness;

import java.time.LocalDateTime;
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

@ExtendWith(MockitoExtension.class)
@MockitoSettings(strictness = Strictness.LENIENT)
class HistoricalContextDocumentServiceCoverageTest {

    @Mock
    private DocumentRepository documentRepository;

    @Mock
    private HistoricalContextRepository contextRepository;

    @Mock
    private UserRepository userRepository;

    @Mock
    private DocumentProcessorFactory documentProcessorFactory;

    @Mock
    private DocumentProcessorStrategy processorStrategy;

    @Mock
    private AiServiceClient aiServiceClient;

    @Mock
    private SupabaseDocumentStorageService supabaseDocumentStorageService;

    @Mock
    private ContentAccessPolicy contentAccessPolicy;

    @InjectMocks
    private HistoricalContextDocumentServiceImpl service;

    private UUID contextId;
    private UUID docId;
    private UUID staffId;
    private User staffUser;
    private HistoricalContext globalContext;
    private Document contextDoc;

    @BeforeEach
    void setUp() {
        contextId = UUID.randomUUID();
        docId = UUID.randomUUID();
        staffId = UUID.randomUUID();
        staffUser = User.builder()
                .uid(staffId)
                .userName("content_admin")
                .role(UserRole.CONTENT_ADMIN)
                .build();
        globalContext = HistoricalContext.builder()
                .contextId(contextId)
                .name("Chien thang Bach Dang")
                .school(null)
                .build();
        contextDoc = Document.builder()
                .docId(docId)
                .entityId(contextId)
                .entityType(EntityType.CONTEXT)
                .createdBy(staffUser)
                .title("Tu lieu Bach Dang")
                .content("Noi dung chi tiet ve tran Bach Dang nam 938")
                .fileUrl("context/file.pdf")
                .documentType(DocumentType.TEXT)
                .uploadedAt(LocalDateTime.now())
                .build();

        when(contentAccessPolicy.documentFilter(any())).thenReturn(d -> true);
    }

    // ── Read & Search ────────────────────────────────────────────────────────

    @Test
    void getAllDocuments_staffIncludesDeleted_andMapsNullCreatorSafely() {
        Document orphanDoc = Document.builder()
                .docId(UUID.randomUUID())
                .entityId(contextId)
                .entityType(EntityType.CONTEXT)
                .createdBy(null)
                .title("Orphan")
                .documentType(DocumentType.TEXT)
                .build();
        when(documentRepository.findAllActive(EntityType.CONTEXT, true))
                .thenReturn(List.of(contextDoc, orphanDoc));

        List<HistoricalContextDocumentResponse> result = service.getAllDocuments("CONTENT_ADMIN");

        assertThat(result).hasSize(2);
        assertThat(result.get(0).getUid()).isEqualTo(staffId.toString());
        assertThat(result.get(0).getUserName()).isEqualTo("content_admin");
        assertThat(result.get(1).getUid()).isNull();
        assertThat(result.get(1).getUserName()).isNull();
    }

    @Test
    void getDocumentsByContextId_staffSkipsContextLookup() {
        when(documentRepository.findByEntityIdAndEntityTypeOrderByUploadDateDesc(contextId, EntityType.CONTEXT, true))
                .thenReturn(List.of(contextDoc));

        List<HistoricalContextDocumentResponse> result = service.getDocumentsByContextId(contextId.toString(), "SYSTEM_ADMIN");

        assertThat(result).hasSize(1);
        verifyNoInteractions(contextRepository);
    }

    @Test
    void getDocumentsByContextId_nonStaff_returnsEmptyWhenContextMissingOrHidden() {
        when(contextRepository.findById(contextId)).thenReturn(Optional.empty());
        assertThat(service.getDocumentsByContextId(contextId.toString(), "CUSTOMER")).isEmpty();

        when(contextRepository.findById(contextId)).thenReturn(Optional.of(globalContext));
        when(contentAccessPolicy.canView(globalContext, "CUSTOMER")).thenReturn(false);
        assertThat(service.getDocumentsByContextId(contextId.toString(), "CUSTOMER")).isEmpty();
    }

    @Test
    void getDocumentsByContextId_nonStaff_returnsDocsWhenContextVisible() {
        when(contextRepository.findById(contextId)).thenReturn(Optional.of(globalContext));
        when(contentAccessPolicy.canView(globalContext, "CUSTOMER")).thenReturn(true);
        when(documentRepository.findByEntityIdAndEntityTypeOrderByUploadDateDesc(contextId, EntityType.CONTEXT, false))
                .thenReturn(List.of(contextDoc));

        List<HistoricalContextDocumentResponse> result = service.getDocumentsByContextId(contextId.toString(), "CUSTOMER");

        assertThat(result).hasSize(1);
        assertThat(result.get(0).getDocId()).isEqualTo(docId.toString());
    }

    @Test
    void getDocumentsByStaffId_returnsFilteredDocs() {
        when(documentRepository.findByUploadedByUidAndEntityTypeOrderByUploadDateDesc(staffId, EntityType.CONTEXT, false))
                .thenReturn(List.of(contextDoc));

        List<HistoricalContextDocumentResponse> result = service.getDocumentsByStaffId(staffId.toString(), "CUSTOMER");

        assertThat(result).hasSize(1);
    }

    @Test
    void searchDocuments_normalizesNullAndWhitespace() {
        when(documentRepository.search("", EntityType.CONTEXT, false)).thenReturn(List.of(contextDoc));
        when(documentRepository.search("bach dang", EntityType.CONTEXT, true)).thenReturn(List.of(contextDoc));

        assertThat(service.searchDocuments(null, "CUSTOMER")).hasSize(1);
        assertThat(service.searchDocuments("  bach dang  ", "CONTENT_ADMIN")).hasSize(1);
    }

    @Test
    void getDocumentById_throwsWhenNotFoundWrongEntityTypeOrCannotView() {
        when(documentRepository.findById(docId)).thenReturn(Optional.empty());
        assertThatThrownBy(() -> service.getDocumentById(docId.toString(), "CUSTOMER"))
                .isInstanceOf(ResourceNotFoundException.class);

        Document charDoc = Document.builder().docId(docId).entityId(contextId).entityType(EntityType.CHARACTER).build();
        when(documentRepository.findById(docId)).thenReturn(Optional.of(charDoc));
        assertThatThrownBy(() -> service.getDocumentById(docId.toString(), "CUSTOMER"))
                .isInstanceOf(ResourceNotFoundException.class);

        when(documentRepository.findById(docId)).thenReturn(Optional.of(contextDoc));
        when(contentAccessPolicy.canView(contextDoc, "CUSTOMER")).thenReturn(false);
        assertThatThrownBy(() -> service.getDocumentById(docId.toString(), "CUSTOMER"))
                .isInstanceOf(ResourceNotFoundException.class);
    }

    @Test
    void getDocumentById_returnsDocumentWhenVisible() {
        when(documentRepository.findById(docId)).thenReturn(Optional.of(contextDoc));
        when(contentAccessPolicy.canView(contextDoc, "CUSTOMER")).thenReturn(true);

        HistoricalContextDocumentResponse res = service.getDocumentById(docId.toString(), "CUSTOMER");

        assertThat(res.getDocId()).isEqualTo(docId.toString());
        assertThat(res.getTitle()).isEqualTo("Tu lieu Bach Dang");
    }

    // ── Create ───────────────────────────────────────────────────────────────

    @Test
    void createDocument_throwsWhenContextMissingUserMissingNonStaffOrSchoolContext() {
        CreateHistoricalContextDocumentRequest req = CreateHistoricalContextDocumentRequest.builder()
                .contextId(contextId.toString())
                .title("Title")
                .content("Some valid content here")
                .build();

        when(contextRepository.findById(contextId)).thenReturn(Optional.empty());
        assertThatThrownBy(() -> service.createDocument(req, staffId.toString()))
                .isInstanceOf(ResourceNotFoundException.class);

        when(contextRepository.findById(contextId)).thenReturn(Optional.of(globalContext));
        when(userRepository.findById(staffId)).thenReturn(Optional.empty());
        assertThatThrownBy(() -> service.createDocument(req, staffId.toString()))
                .isInstanceOf(ResourceNotFoundException.class);

        User customer = User.builder().uid(staffId).role(UserRole.CUSTOMER).build();
        when(userRepository.findById(staffId)).thenReturn(Optional.of(customer));
        assertThatThrownBy(() -> service.createDocument(req, staffId.toString()))
                .isInstanceOf(ForbiddenException.class);

        User nullRoleUser = User.builder().uid(staffId).role(null).build();
        when(userRepository.findById(staffId)).thenReturn(Optional.of(nullRoleUser));
        assertThatThrownBy(() -> service.createDocument(req, staffId.toString()))
                .isInstanceOf(ForbiddenException.class);

        HistoricalContext schoolContext = HistoricalContext.builder()
                .contextId(contextId)
                .school(School.builder().id(UUID.randomUUID()).build())
                .build();
        when(contextRepository.findById(contextId)).thenReturn(Optional.of(schoolContext));
        when(userRepository.findById(staffId)).thenReturn(Optional.of(staffUser));
        assertThatThrownBy(() -> service.createDocument(req, staffId.toString()))
                .isInstanceOf(ForbiddenException.class);
    }

    @Test
    void createDocument_happyPath_defaultsToTextAndTriggersAiProcessing() {
        CreateHistoricalContextDocumentRequest req = CreateHistoricalContextDocumentRequest.builder()
                .contextId(contextId.toString())
                .title("Tai lieu moi")
                .content("Raw content with staging image")
                .fileUrl("https://cdn/doc.txt")
                .type(null)
                .build();

        when(contextRepository.findById(contextId)).thenReturn(Optional.of(globalContext));
        when(userRepository.findById(staffId)).thenReturn(Optional.of(staffUser));
        when(documentProcessorFactory.getStrategy(DocumentType.TEXT)).thenReturn(processorStrategy);
        when(supabaseDocumentStorageService.commitStagingImages("Raw content with staging image"))
                .thenReturn("Committed content");
        when(processorStrategy.processContent("Committed content")).thenReturn("Processed content");
        when(documentRepository.save(any(Document.class))).thenAnswer(inv -> {
            Document d = inv.getArgument(0);
            d.setDocId(docId);
            return d;
        });

        HistoricalContextDocumentResponse res = service.createDocument(req, staffId.toString());

        assertThat(res.getDocId()).isEqualTo(docId.toString());
        assertThat(res.getType()).isEqualTo(DocumentType.TEXT);
        assertThat(res.getContent()).isEqualTo("Processed content");
        verify(aiServiceClient).processDocumentAsync(docId.toString(), contextId.toString(), "Processed content");
    }

    // ── Update ───────────────────────────────────────────────────────────────

    @Test
    void updateDocument_throwsWhenNotFoundWrongTypeNonStaffOrSchoolParent() {
        UpdateHistoricalContextDocumentRequest req = UpdateHistoricalContextDocumentRequest.builder()
                .title("Updated")
                .build();

        when(documentRepository.findById(docId)).thenReturn(Optional.empty());
        assertThatThrownBy(() -> service.updateDocument(docId.toString(), req, staffId.toString(), "CONTENT_ADMIN"))
                .isInstanceOf(ResourceNotFoundException.class);

        Document charDoc = Document.builder().docId(docId).entityId(contextId).entityType(EntityType.CHARACTER).build();
        when(documentRepository.findById(docId)).thenReturn(Optional.of(charDoc));
        assertThatThrownBy(() -> service.updateDocument(docId.toString(), req, staffId.toString(), "CONTENT_ADMIN"))
                .isInstanceOf(ResourceNotFoundException.class);

        when(documentRepository.findById(docId)).thenReturn(Optional.of(contextDoc));
        assertThatThrownBy(() -> service.updateDocument(docId.toString(), req, staffId.toString(), "TEACHER"))
                .isInstanceOf(ForbiddenException.class);

        HistoricalContext schoolCtx = HistoricalContext.builder()
                .contextId(contextId)
                .school(School.builder().id(UUID.randomUUID()).build())
                .build();
        when(contextRepository.findById(contextId)).thenReturn(Optional.of(schoolCtx));
        assertThatThrownBy(() -> service.updateDocument(docId.toString(), req, staffId.toString(), "CONTENT_ADMIN"))
                .isInstanceOf(ForbiddenException.class);
    }

    @Test
    void updateDocument_updatesAllFieldsAndReprocessesAi() {
        UpdateHistoricalContextDocumentRequest req = UpdateHistoricalContextDocumentRequest.builder()
                .title("New Title")
                .fileUrl("new/url.pdf")
                .type(DocumentType.PDF)
                .content("Updated rich content")
                .build();

        when(documentRepository.findById(docId)).thenReturn(Optional.of(contextDoc));
        when(contextRepository.findById(contextId)).thenReturn(Optional.of(globalContext));
        when(documentProcessorFactory.getStrategy(DocumentType.PDF)).thenReturn(processorStrategy);
        when(supabaseDocumentStorageService.commitStagingImages("Updated rich content")).thenReturn("Committed");
        when(processorStrategy.processContent("Committed")).thenReturn("Processed");
        when(documentRepository.save(any(Document.class))).thenAnswer(inv -> inv.getArgument(0));

        HistoricalContextDocumentResponse res = service.updateDocument(docId.toString(), req, staffId.toString(), "CONTENT_ADMIN");

        assertThat(res.getTitle()).isEqualTo("New Title");
        assertThat(res.getFileUrl()).isEqualTo("new/url.pdf");
        assertThat(res.getType()).isEqualTo(DocumentType.PDF);
        assertThat(res.getContent()).isEqualTo("Processed");
        verify(aiServiceClient).processDocumentAsync(docId.toString(), contextId.toString(), "Processed");
    }

    @Test
    void updateDocument_blankFields_skipsUpdatesAndAiReprocessing() {
        UpdateHistoricalContextDocumentRequest req = UpdateHistoricalContextDocumentRequest.builder()
                .title("   ")
                .content("   ")
                .build();

        when(documentRepository.findById(docId)).thenReturn(Optional.of(contextDoc));
        when(contextRepository.findById(contextId)).thenReturn(Optional.of(globalContext));
        when(documentRepository.save(any(Document.class))).thenAnswer(inv -> inv.getArgument(0));

        HistoricalContextDocumentResponse res = service.updateDocument(docId.toString(), req, staffId.toString(), "CONTENT_ADMIN");

        assertThat(res.getTitle()).isEqualTo("Tu lieu Bach Dang");
        verify(aiServiceClient, never()).processDocumentAsync(any(), any(), any());
    }

    // ── Delete ───────────────────────────────────────────────────────────────

    @Test
    void deleteDocument_throwsWhenNotFoundWrongTypeNonStaffOrSchoolParent() {
        when(documentRepository.findById(docId)).thenReturn(Optional.empty());
        assertThatThrownBy(() -> service.deleteDocument(docId.toString(), staffId.toString(), "CONTENT_ADMIN"))
                .isInstanceOf(ResourceNotFoundException.class);

        Document charDoc = Document.builder().docId(docId).entityId(contextId).entityType(EntityType.CHARACTER).build();
        when(documentRepository.findById(docId)).thenReturn(Optional.of(charDoc));
        assertThatThrownBy(() -> service.deleteDocument(docId.toString(), staffId.toString(), "CONTENT_ADMIN"))
                .isInstanceOf(ResourceNotFoundException.class);

        when(documentRepository.findById(docId)).thenReturn(Optional.of(contextDoc));
        assertThatThrownBy(() -> service.deleteDocument(docId.toString(), staffId.toString(), "CUSTOMER"))
                .isInstanceOf(ForbiddenException.class);

        HistoricalContext schoolCtx = HistoricalContext.builder()
                .contextId(contextId)
                .school(School.builder().id(UUID.randomUUID()).build())
                .build();
        when(contextRepository.findById(contextId)).thenReturn(Optional.of(schoolCtx));
        assertThatThrownBy(() -> service.deleteDocument(docId.toString(), staffId.toString(), "CONTENT_ADMIN"))
                .isInstanceOf(ForbiddenException.class);
    }

    @Test
    void deleteDocument_happyPath_cleansStorageDeletesAndNotifiesAi() {
        when(documentRepository.findById(docId)).thenReturn(Optional.of(contextDoc));
        when(contextRepository.findById(contextId)).thenReturn(Optional.of(globalContext));

        service.deleteDocument(docId.toString(), staffId.toString(), "CONTENT_ADMIN");

        verify(supabaseDocumentStorageService).deleteDocumentStorageAssets("context/file.pdf", contextDoc.getContent());
        verify(documentRepository).delete(contextDoc);
        verify(aiServiceClient).deleteDocumentAsync(docId.toString());
    }
}
