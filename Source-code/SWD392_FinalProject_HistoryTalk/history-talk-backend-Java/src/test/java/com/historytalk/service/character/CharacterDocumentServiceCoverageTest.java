package com.historytalk.service.character;

import com.historytalk.dto.character.CharacterDocumentResponse;
import com.historytalk.dto.character.CreateCharacterDocumentRequest;
import com.historytalk.dto.character.UpdateCharacterDocumentRequest;
import com.historytalk.entity.character.Character;
import com.historytalk.entity.document.Document;
import com.historytalk.entity.enums.DocumentType;
import com.historytalk.entity.enums.EntityType;
import com.historytalk.entity.enums.UserRole;
import com.historytalk.entity.school.School;
import com.historytalk.entity.user.User;
import com.historytalk.exception.ForbiddenException;
import com.historytalk.exception.ResourceNotFoundException;
import com.historytalk.repository.CharacterRepository;
import com.historytalk.repository.DocumentRepository;
import com.historytalk.repository.UserRepository;
import com.historytalk.security.ContentAccessPolicy;
import com.historytalk.service.chat.AiServiceClient;
import com.historytalk.service.document.SupabaseDocumentStorageService;
import com.historytalk.service.historicalContext.strategy.DocumentProcessorFactory;
import com.historytalk.service.historicalContext.strategy.DocumentProcessorStrategy;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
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
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
@MockitoSettings(strictness = Strictness.LENIENT)
class CharacterDocumentServiceCoverageTest {

    @Mock
    private DocumentRepository documentRepository;

    @Mock
    private CharacterRepository characterRepository;

    @Mock
    private UserRepository userRepository;

    @Mock
    private DocumentProcessorFactory documentProcessorFactory;

    @Mock
    private AiServiceClient aiServiceClient;

    @Mock
    private SupabaseDocumentStorageService supabaseDocumentStorageService;

    @Mock
    private ContentAccessPolicy contentAccessPolicy;

    @InjectMocks
    private CharacterDocumentServiceImpl service;

    @BeforeEach
    void setUp() {
        when(contentAccessPolicy.documentFilter(any())).thenReturn(doc -> true);
    }

    // ── Read & Search methods ───────────────────────────────────────────────

    @Test
    void getAllDocumentsUsesIncludeDeletedForStaffAndFiltersForNonStaff() {
        UUID charId = UUID.randomUUID();
        User author = User.builder().uid(UUID.randomUUID()).userName("editor").build();
        Document visibleDoc = Document.builder()
                .docId(UUID.randomUUID())
                .entityId(charId)
                .entityType(EntityType.CHARACTER)
                .title("Biography")
                .content("Detailed content")
                .fileUrl("character/1.pdf")
                .documentType(DocumentType.MARKDOWN)
                .createdBy(author)
                .uploadedAt(LocalDateTime.now())
                .build();
        Document hiddenDoc = Document.builder()
                .docId(UUID.randomUUID())
                .entityId(charId)
                .entityType(EntityType.CHARACTER)
                .title("Hidden")
                .createdBy(null)
                .build();

        when(documentRepository.findAllActive(EntityType.CHARACTER, true)).thenReturn(List.of(visibleDoc, hiddenDoc));
        List<CharacterDocumentResponse> staffList = service.getAllDocuments("CONTENT_ADMIN");
        assertThat(staffList).hasSize(2);
        assertThat(staffList.get(0).getUid()).isEqualTo(author.getUid().toString());
        assertThat(staffList.get(0).getUserName()).isEqualTo("editor");
        assertThat(staffList.get(1).getUid()).isNull();
        assertThat(staffList.get(1).getUserName()).isNull();

        when(documentRepository.findAllActive(EntityType.CHARACTER, false)).thenReturn(List.of(visibleDoc, hiddenDoc));
        when(contentAccessPolicy.documentFilter("USER")).thenReturn(d -> d == visibleDoc);
        List<CharacterDocumentResponse> userList = service.getAllDocuments("USER");
        assertThat(userList).hasSize(1);
        assertThat(userList.get(0).getTitle()).isEqualTo("Biography");
    }

    @Test
    void getDocumentsByCharacterIdAndStaffIdDelegateAndFilter() {
        UUID charId = UUID.randomUUID();
        UUID staffId = UUID.randomUUID();
        Document doc = Document.builder()
                .docId(UUID.randomUUID())
                .entityId(charId)
                .entityType(EntityType.CHARACTER)
                .title("Letter")
                .documentType(DocumentType.TEXT)
                .build();

        when(documentRepository.findByEntityIdAndEntityTypeOrderByUploadDateDesc(charId, EntityType.CHARACTER, false))
                .thenReturn(List.of(doc));
        List<CharacterDocumentResponse> byChar = service.getDocumentsByCharacterId(charId.toString(), "USER");
        assertThat(byChar).hasSize(1);
        assertThat(byChar.get(0).getCharacterId()).isEqualTo(charId.toString());

        when(documentRepository.findByUploadedByUidAndEntityTypeOrderByUploadDateDesc(staffId, EntityType.CHARACTER, true))
                .thenReturn(List.of(doc));
        List<CharacterDocumentResponse> byStaff = service.getDocumentsByStaffId(staffId.toString(), "SYSTEM_ADMIN");
        assertThat(byStaff).hasSize(1);
    }

    @Test
    void searchDocumentsNormalizesKeywordAndNull() {
        Document doc = Document.builder()
                .docId(UUID.randomUUID())
                .entityId(UUID.randomUUID())
                .entityType(EntityType.CHARACTER)
                .title("Hich tuong si")
                .build();

        when(documentRepository.search("hich", EntityType.CHARACTER, false)).thenReturn(List.of(doc));
        assertThat(service.searchDocuments("  hich  ", "USER")).hasSize(1);

        when(documentRepository.search("", EntityType.CHARACTER, true)).thenReturn(List.of());
        assertThat(service.searchDocuments(null, "ADMIN")).isEmpty();
    }

    @Test
    void getDocumentByIdValidatesExistenceEntityTypeAndAccess() {
        UUID docId = UUID.randomUUID();
        UUID charId = UUID.randomUUID();

        when(documentRepository.findById(docId)).thenReturn(Optional.empty());
        assertThatThrownBy(() -> service.getDocumentById(docId.toString(), "USER"))
                .isInstanceOf(ResourceNotFoundException.class);

        Document contextDoc = Document.builder()
                .docId(docId)
                .entityId(charId)
                .entityType(EntityType.CONTEXT)
                .build();
        when(documentRepository.findById(docId)).thenReturn(Optional.of(contextDoc));
        assertThatThrownBy(() -> service.getDocumentById(docId.toString(), "USER"))
                .isInstanceOf(ResourceNotFoundException.class);

        Document charDoc = Document.builder()
                .docId(docId)
                .entityId(charId)
                .entityType(EntityType.CHARACTER)
                .title("Memoir")
                .build();
        when(documentRepository.findById(docId)).thenReturn(Optional.of(charDoc));
        when(contentAccessPolicy.canView(charDoc, "USER")).thenReturn(false);
        assertThatThrownBy(() -> service.getDocumentById(docId.toString(), "USER"))
                .isInstanceOf(ResourceNotFoundException.class);

        when(contentAccessPolicy.canView(charDoc, "USER")).thenReturn(true);
        CharacterDocumentResponse res = service.getDocumentById(docId.toString(), "USER");
        assertThat(res.getDocId()).isEqualTo(docId.toString());
        assertThat(res.getTitle()).isEqualTo("Memoir");
    }

    // ── createDocument ──────────────────────────────────────────────────────

    @Test
    void createDocumentRejectsMissingCharacterMissingUserNonStaffAndLocalCharacter() {
        UUID charId = UUID.randomUUID();
        UUID userId = UUID.randomUUID();
        CreateCharacterDocumentRequest req = CreateCharacterDocumentRequest.builder()
                .characterId(charId.toString())
                .title("New Doc")
                .content("Some long historical content")
                .build();

        when(characterRepository.findById(charId)).thenReturn(Optional.empty());
        assertThatThrownBy(() -> service.createDocument(req, userId.toString()))
                .isInstanceOf(ResourceNotFoundException.class);

        Character character = Character.builder().characterId(charId).name("Hero").build();
        when(characterRepository.findById(charId)).thenReturn(Optional.of(character));
        when(userRepository.findById(userId)).thenReturn(Optional.empty());
        assertThatThrownBy(() -> service.createDocument(req, userId.toString()))
                .isInstanceOf(ResourceNotFoundException.class);

        User teacher = User.builder().uid(userId).userName("t").role(UserRole.TEACHER).build();
        when(userRepository.findById(userId)).thenReturn(Optional.of(teacher));
        assertThatThrownBy(() -> service.createDocument(req, userId.toString()))
                .isInstanceOf(ForbiddenException.class);

        User roleless = User.builder().uid(userId).userName("r").role(null).build();
        when(userRepository.findById(userId)).thenReturn(Optional.of(roleless));
        assertThatThrownBy(() -> service.createDocument(req, userId.toString()))
                .isInstanceOf(ForbiddenException.class);

        User staff = User.builder().uid(userId).userName("staff").role(UserRole.CONTENT_ADMIN).build();
        character.setSchool(School.builder().id(UUID.randomUUID()).name("S").schoolCode("S").build());
        when(userRepository.findById(userId)).thenReturn(Optional.of(staff));
        assertThatThrownBy(() -> service.createDocument(req, userId.toString()))
                .isInstanceOf(ForbiddenException.class)
                .hasMessageContaining("nhân vật nội bộ");
    }

    @Test
    void createDocumentCommitsImagesProcessesSavesAndTriggersAiIndexing() {
        UUID charId = UUID.randomUUID();
        UUID userId = UUID.randomUUID();
        UUID savedDocId = UUID.randomUUID();
        Character character = Character.builder().characterId(charId).name("Hero").build();
        User staff = User.builder().uid(userId).userName("staff").role(UserRole.CONTENT_ADMIN).build();
        DocumentProcessorStrategy strategy = mock(DocumentProcessorStrategy.class);

        CreateCharacterDocumentRequest req = CreateCharacterDocumentRequest.builder()
                .characterId(charId.toString())
                .title("Biography")
                .content("raw ![img](/historical-images/staging/a.png)")
                .fileUrl("character/doc.pdf")
                .type(null) // defaults to TEXT
                .build();

        when(characterRepository.findById(charId)).thenReturn(Optional.of(character));
        when(userRepository.findById(userId)).thenReturn(Optional.of(staff));
        when(documentProcessorFactory.getStrategy(DocumentType.TEXT)).thenReturn(strategy);
        when(supabaseDocumentStorageService.commitStagingImages(req.getContent())).thenReturn("committed content");
        when(strategy.processContent("committed content")).thenReturn("processed content");
        when(documentRepository.save(any(Document.class))).thenAnswer(inv -> {
            Document d = inv.getArgument(0);
            d.setDocId(savedDocId);
            return d;
        });

        CharacterDocumentResponse response = service.createDocument(req, userId.toString());

        assertThat(response.getDocId()).isEqualTo(savedDocId.toString());
        assertThat(response.getType()).isEqualTo(DocumentType.TEXT);
        assertThat(response.getContent()).isEqualTo("processed content");
        verify(aiServiceClient).processDocumentAsync(savedDocId.toString(), charId.toString(), "processed content");
    }

    @Test
    void createDocumentUsesExplicitDocumentType() {
        UUID charId = UUID.randomUUID();
        UUID userId = UUID.randomUUID();
        Character character = Character.builder().characterId(charId).name("Hero").build();
        User staff = User.builder().uid(userId).userName("admin").role(UserRole.SYSTEM_ADMIN).build();
        DocumentProcessorStrategy strategy = mock(DocumentProcessorStrategy.class);

        CreateCharacterDocumentRequest req = CreateCharacterDocumentRequest.builder()
                .characterId(charId.toString())
                .title("Markdown Doc")
                .content("# Heading content here")
                .type(DocumentType.MARKDOWN)
                .build();

        when(characterRepository.findById(charId)).thenReturn(Optional.of(character));
        when(userRepository.findById(userId)).thenReturn(Optional.of(staff));
        when(documentProcessorFactory.getStrategy(DocumentType.MARKDOWN)).thenReturn(strategy);
        when(supabaseDocumentStorageService.commitStagingImages(req.getContent())).thenReturn("# Heading content here");
        when(strategy.processContent("# Heading content here")).thenReturn("# Heading content here");
        when(documentRepository.save(any(Document.class))).thenAnswer(inv -> {
            Document d = inv.getArgument(0);
            d.setDocId(UUID.randomUUID());
            return d;
        });

        CharacterDocumentResponse response = service.createDocument(req, userId.toString());

        assertThat(response.getType()).isEqualTo(DocumentType.MARKDOWN);
    }

    // ── updateDocument ──────────────────────────────────────────────────────

    @Test
    void updateDocumentRejectsNotFoundWrongEntityTypeNonStaffAndLocalParent() {
        UUID docId = UUID.randomUUID();
        UUID charId = UUID.randomUUID();
        UpdateCharacterDocumentRequest req = UpdateCharacterDocumentRequest.builder().title("Updated").build();

        when(documentRepository.findById(docId)).thenReturn(Optional.empty());
        assertThatThrownBy(() -> service.updateDocument(docId.toString(), req, "u1", "CONTENT_ADMIN"))
                .isInstanceOf(ResourceNotFoundException.class);

        Document ctxDoc = Document.builder().docId(docId).entityId(charId).entityType(EntityType.CONTEXT).build();
        when(documentRepository.findById(docId)).thenReturn(Optional.of(ctxDoc));
        assertThatThrownBy(() -> service.updateDocument(docId.toString(), req, "u1", "CONTENT_ADMIN"))
                .isInstanceOf(ResourceNotFoundException.class);

        Document charDoc = Document.builder().docId(docId).entityId(charId).entityType(EntityType.CHARACTER).build();
        when(documentRepository.findById(docId)).thenReturn(Optional.of(charDoc));
        assertThatThrownBy(() -> service.updateDocument(docId.toString(), req, "u1", "USER"))
                .isInstanceOf(ForbiddenException.class);

        Character localChar = Character.builder()
                .characterId(charId)
                .school(School.builder().id(UUID.randomUUID()).name("S").schoolCode("S").build())
                .build();
        when(characterRepository.findById(charId)).thenReturn(Optional.of(localChar));
        assertThatThrownBy(() -> service.updateDocument(docId.toString(), req, "u1", "CONTENT_ADMIN"))
                .isInstanceOf(ForbiddenException.class)
                .hasMessageContaining("nhân vật nội bộ");
    }

    @Test
    void updateDocumentUpdatesAllFieldsAndReprocessesWhenContentProvided() {
        UUID docId = UUID.randomUUID();
        UUID charId = UUID.randomUUID();
        Document existing = Document.builder()
                .docId(docId)
                .entityId(charId)
                .entityType(EntityType.CHARACTER)
                .title("Old")
                .content("Old content")
                .documentType(DocumentType.TEXT)
                .build();
        DocumentProcessorStrategy strategy = mock(DocumentProcessorStrategy.class);

        UpdateCharacterDocumentRequest req = UpdateCharacterDocumentRequest.builder()
                .title("New Title")
                .fileUrl("character/new.pdf")
                .type(DocumentType.MARKDOWN)
                .content("New markdown content")
                .build();

        when(documentRepository.findById(docId)).thenReturn(Optional.of(existing));
        when(characterRepository.findById(charId)).thenReturn(Optional.of(Character.builder().characterId(charId).build()));
        when(documentProcessorFactory.getStrategy(DocumentType.MARKDOWN)).thenReturn(strategy);
        when(supabaseDocumentStorageService.commitStagingImages("New markdown content")).thenReturn("Committed");
        when(strategy.processContent("Committed")).thenReturn("Processed");
        when(documentRepository.save(any(Document.class))).thenAnswer(inv -> inv.getArgument(0));

        CharacterDocumentResponse updated = service.updateDocument(docId.toString(), req, "u1", "CONTENT_ADMIN");

        assertThat(updated.getTitle()).isEqualTo("New Title");
        assertThat(updated.getFileUrl()).isEqualTo("character/new.pdf");
        assertThat(updated.getType()).isEqualTo(DocumentType.MARKDOWN);
        assertThat(updated.getContent()).isEqualTo("Processed");
        verify(aiServiceClient).processDocumentAsync(docId.toString(), charId.toString(), "Processed");
    }

    @Test
    void updateDocumentSkipsReprocessingWhenContentIsBlankOrNull() {
        UUID docId = UUID.randomUUID();
        UUID charId = UUID.randomUUID();
        Document existing = Document.builder()
                .docId(docId)
                .entityId(charId)
                .entityType(EntityType.CHARACTER)
                .title("Keep Title")
                .content("Keep Content")
                .documentType(DocumentType.TEXT)
                .build();

        UpdateCharacterDocumentRequest req = UpdateCharacterDocumentRequest.builder()
                .title("   ")
                .content("   ")
                .fileUrl(null)
                .type(null)
                .build();

        when(documentRepository.findById(docId)).thenReturn(Optional.of(existing));
        when(characterRepository.findById(charId)).thenReturn(Optional.empty());
        when(documentRepository.save(any(Document.class))).thenAnswer(inv -> inv.getArgument(0));

        CharacterDocumentResponse updated = service.updateDocument(docId.toString(), req, "u1", "SYSTEM_ADMIN");

        assertThat(updated.getTitle()).isEqualTo("Keep Title");
        assertThat(updated.getContent()).isEqualTo("Keep Content");
        verify(documentProcessorFactory, never()).getStrategy(any());
        verify(aiServiceClient, never()).processDocumentAsync(any(), any(), any());
    }

    // ── deleteDocument ──────────────────────────────────────────────────────

    @Test
    void deleteDocumentRejectsNotFoundWrongTypeNonStaffAndLocalParent() {
        UUID docId = UUID.randomUUID();
        UUID charId = UUID.randomUUID();

        when(documentRepository.findById(docId)).thenReturn(Optional.empty());
        assertThatThrownBy(() -> service.deleteDocument(docId.toString(), "u1", "CONTENT_ADMIN"))
                .isInstanceOf(ResourceNotFoundException.class);

        Document ctxDoc = Document.builder().docId(docId).entityId(charId).entityType(EntityType.CONTEXT).build();
        when(documentRepository.findById(docId)).thenReturn(Optional.of(ctxDoc));
        assertThatThrownBy(() -> service.deleteDocument(docId.toString(), "u1", "CONTENT_ADMIN"))
                .isInstanceOf(ResourceNotFoundException.class);

        Document charDoc = Document.builder().docId(docId).entityId(charId).entityType(EntityType.CHARACTER).build();
        when(documentRepository.findById(docId)).thenReturn(Optional.of(charDoc));
        assertThatThrownBy(() -> service.deleteDocument(docId.toString(), "u1", "TEACHER"))
                .isInstanceOf(ForbiddenException.class);

        Character localChar = Character.builder()
                .characterId(charId)
                .school(School.builder().id(UUID.randomUUID()).name("S").schoolCode("S").build())
                .build();
        when(characterRepository.findById(charId)).thenReturn(Optional.of(localChar));
        assertThatThrownBy(() -> service.deleteDocument(docId.toString(), "u1", "CONTENT_ADMIN"))
                .isInstanceOf(ForbiddenException.class);
    }

    @Test
    void deleteDocumentCleansUpStorageDeletesEntityAndNotifiesAi() {
        UUID docId = UUID.randomUUID();
        UUID charId = UUID.randomUUID();
        Document doc = Document.builder()
                .docId(docId)
                .entityId(charId)
                .entityType(EntityType.CHARACTER)
                .fileUrl("character/doc.pdf")
                .content("content with image")
                .build();

        when(documentRepository.findById(docId)).thenReturn(Optional.of(doc));
        when(characterRepository.findById(charId)).thenReturn(Optional.of(Character.builder().characterId(charId).build()));

        service.deleteDocument(docId.toString(), "u1", "CONTENT_ADMIN");

        verify(supabaseDocumentStorageService).deleteDocumentStorageAssets("character/doc.pdf", "content with image");
        verify(documentRepository).delete(doc);
        verify(aiServiceClient).deleteDocumentAsync(docId.toString());
    }
}
