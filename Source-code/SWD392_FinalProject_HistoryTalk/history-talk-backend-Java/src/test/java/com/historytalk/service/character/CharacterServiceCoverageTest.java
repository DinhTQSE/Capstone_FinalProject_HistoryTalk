package com.historytalk.service.character;

import com.historytalk.dto.PaginatedResponse;
import com.historytalk.dto.character.CharacterResponse;
import com.historytalk.dto.character.CreateCharacterRequest;
import com.historytalk.dto.character.UpdateCharacterRequest;
import com.historytalk.entity.character.Character;
import com.historytalk.entity.chat.ChatSession;
import com.historytalk.entity.chat.Message;
import com.historytalk.entity.document.Document;
import com.historytalk.entity.enums.AssignmentType;
import com.historytalk.entity.enums.ContentStatus;
import com.historytalk.entity.enums.EntityType;
import com.historytalk.entity.enums.EventEra;
import com.historytalk.entity.enums.UserRole;
import com.historytalk.entity.historicalContext.HistoricalContext;
import com.historytalk.entity.school.School;
import com.historytalk.entity.user.User;
import com.historytalk.exception.ForbiddenException;
import com.historytalk.exception.InvalidRequestException;
import com.historytalk.exception.ResourceNotFoundException;
import com.historytalk.repository.CharacterRepository;
import com.historytalk.repository.DocumentRepository;
import com.historytalk.repository.HistoricalContextRepository;
import com.historytalk.repository.UserRepository;
import com.historytalk.security.ContentAccessPolicy;
import com.historytalk.service.common.CascadeSoftDeleteHelper;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.mockito.junit.jupiter.MockitoSettings;
import org.mockito.quality.Strictness;
import org.springframework.data.domain.PageImpl;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Pageable;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.test.util.ReflectionTestUtils;

import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashSet;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyCollection;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
@MockitoSettings(strictness = Strictness.LENIENT)
class CharacterServiceCoverageTest {

    @Mock
    private CharacterRepository characterRepository;

    @Mock
    private HistoricalContextRepository contextRepository;

    @Mock
    private UserRepository userRepository;

    @Mock
    private DocumentRepository documentRepository;

    @Mock
    private ContentAccessPolicy contentAccessPolicy;

    @Mock
    private CascadeSoftDeleteHelper cascadeSoftDeleteHelper;

    @InjectMocks
    private CharacterServiceImpl characterService;

    @BeforeEach
    void setUp() {
        when(contentAccessPolicy.contextFilter(any(String.class))).thenReturn(ctx -> true);
        ReflectionTestUtils.setField(characterService, "cascadeSoftDeleteHelper", cascadeSoftDeleteHelper);
    }

    @AfterEach
    void tearDown() {
        SecurityContextHolder.clearContext();
    }

    // ── getAllCharacters ────────────────────────────────────────────────────

    @Test
    void getAllCharactersFiltersByEraNormalizesSearchAndClampsPagination() {
        UUID ctxId = UUID.randomUUID();
        HistoricalContext ctx = HistoricalContext.builder()
                .contextId(ctxId)
                .name("Bach Dang 1288")
                .era(EventEra.MEDIEVAL)
                .year(1288)
                .isPublished(true)
                .build();
        User creator = User.builder().uid(UUID.randomUUID()).userName("admin").build();
        Character active = Character.builder()
                .characterId(UUID.randomUUID())
                .name("Tran Hung Dao")
                .background("General")
                .isPublished(true)
                .createdBy(creator)
                .historicalContexts(new HashSet<>(Set.of(ctx)))
                .build();
        Character draftWithoutCreator = Character.builder()
                .characterId(UUID.randomUUID())
                .name("Le Loi")
                .background("Emperor")
                .isPublished(false)
                .createdBy(null)
                .historicalContexts(null)
                .build();
        Document contextDoc = Document.builder()
                .docId(UUID.randomUUID())
                .entityId(ctxId)
                .entityType(EntityType.CONTEXT)
                .title("Chien thang Bach Dang")
                .build();

        when(characterRepository.findAllWithFilter(eq("tran"), eq(EventEra.MEDIEVAL), eq(false), eq(false), any(Pageable.class)))
                .thenReturn(new PageImpl<>(List.of(active, draftWithoutCreator), PageRequest.of(0, 20), 2));
        when(documentRepository.findByEntityIdInAndEntityTypeOrderByUploadDateDesc(anyCollection(), eq(EntityType.CONTEXT), eq(false)))
                .thenReturn(List.of(contextDoc));

        PaginatedResponse<CharacterResponse> response =
                characterService.getAllCharacters("  Tran  ", " medieval ", 0, 50, "USER");

        assertThat(response.getContent()).hasSize(2);
        assertThat(response.getPageSize()).isEqualTo(20);
        assertThat(response.getCurrentPage()).isEqualTo(0);

        CharacterResponse first = response.getContent().get(0);
        assertThat(first.getStatus()).isEqualTo(ContentStatus.ACTIVE);
        assertThat(first.getEra()).isEqualTo(EventEra.MEDIEVAL);
        assertThat(first.getContext().getContextId()).isEqualTo(ctxId.toString());
        assertThat(first.getEvents()).hasSize(1);
        assertThat(first.getEvents().get(0).getName()).isEqualTo("Chien thang Bach Dang");
        assertThat(first.getCreatedBy().getUserName()).isEqualTo("admin");

        CharacterResponse second = response.getContent().get(1);
        assertThat(second.getStatus()).isEqualTo(ContentStatus.DRAFT);
        assertThat(second.getContext()).isNull();
        assertThat(second.getContexts()).isEmpty();
        assertThat(second.getCreatedBy()).isNull();
    }

    @Test
    void getAllCharactersReturnsEmptyListWhenNoMatches() {
        when(characterRepository.findAllWithFilter(eq(""), eq(null), eq(true), eq(false), any(Pageable.class)))
                .thenReturn(new PageImpl<>(List.of()));

        PaginatedResponse<CharacterResponse> response =
                characterService.getAllCharacters(null, "  ", 1, 10, "SYSTEM_ADMIN");

        assertThat(response.getContent()).isEmpty();
        assertThat(response.getTotalElements()).isZero();
    }

    @Test
    void getAllCharactersThrowsOnInvalidEra() {
        assertThatThrownBy(() -> characterService.getAllCharacters("a", "UNKNOWN_ERA", 1, 10, "USER"))
                .isInstanceOf(InvalidRequestException.class)
                .hasMessageContaining("era");
    }

    // ── getCharacterById & findVisibleCharacter ─────────────────────────────

    @Test
    void findVisibleCharacterThrowsWhenMissingOrHidden() {
        UUID id = UUID.randomUUID();
        when(characterRepository.findById(id)).thenReturn(Optional.empty());

        assertThatThrownBy(() -> characterService.findVisibleCharacter(id.toString(), "USER"))
                .isInstanceOf(ResourceNotFoundException.class);

        Character hidden = Character.builder().characterId(id).name("Draft").isPublished(false).build();
        when(characterRepository.findById(id)).thenReturn(Optional.of(hidden));
        when(contentAccessPolicy.canView(hidden, "USER")).thenReturn(false);

        assertThatThrownBy(() -> characterService.findVisibleCharacter(id.toString(), "USER"))
                .isInstanceOf(ResourceNotFoundException.class);
    }

    @Test
    void getCharacterByIdLoadsPrimaryContextDocuments() {
        UUID charId = UUID.randomUUID();
        UUID ctxId = UUID.randomUUID();
        HistoricalContext ctx = HistoricalContext.builder()
                .contextId(ctxId)
                .name("Dien Bien Phu")
                .era(EventEra.CONTEMPORARY)
                .year(1954)
                .build();
        Character character = Character.builder()
                .characterId(charId)
                .name("Vo Nguyen Giap")
                .isPublished(true)
                .historicalContexts(new HashSet<>(Set.of(ctx)))
                .build();
        Document doc = Document.builder()
                .docId(UUID.randomUUID())
                .entityId(ctxId)
                .entityType(EntityType.CONTEXT)
                .title("Chien dich Dien Bien Phu")
                .build();

        when(characterRepository.findById(charId)).thenReturn(Optional.of(character));
        when(contentAccessPolicy.canView(character, "USER")).thenReturn(true);
        when(documentRepository.findByEntityIdAndEntityTypeOrderByUploadDateDesc(ctxId, EntityType.CONTEXT, false))
                .thenReturn(List.of(doc));

        CharacterResponse response = characterService.getCharacterById(charId.toString(), "USER");

        assertThat(response.getName()).isEqualTo("Vo Nguyen Giap");
        assertThat(response.getEvents()).hasSize(1);
        assertThat(response.getContext().getName()).isEqualTo("Dien Bien Phu");
    }

    // ── getCharactersByContext ──────────────────────────────────────────────

    @Test
    void getCharactersByContextThrowsWhenContextMissingOrNotVisible() {
        UUID ctxId = UUID.randomUUID();
        when(contextRepository.findById(ctxId)).thenReturn(Optional.empty());

        assertThatThrownBy(() -> characterService.getCharactersByContext(ctxId.toString(), "USER"))
                .isInstanceOf(ResourceNotFoundException.class);

        HistoricalContext ctx = HistoricalContext.builder().contextId(ctxId).name("Hidden").build();
        when(contextRepository.findById(ctxId)).thenReturn(Optional.of(ctx));
        when(contentAccessPolicy.canView(ctx, "USER")).thenReturn(false);

        assertThatThrownBy(() -> characterService.getCharactersByContext(ctxId.toString(), "USER"))
                .isInstanceOf(ResourceNotFoundException.class);
    }

    @Test
    void getCharactersByContextFiltersByVisibility() {
        UUID ctxId = UUID.randomUUID();
        HistoricalContext ctx = HistoricalContext.builder().contextId(ctxId).name("Lam Son").build();
        Character visible = Character.builder().characterId(UUID.randomUUID()).name("Le Loi").isPublished(true).build();
        Character hidden = Character.builder().characterId(UUID.randomUUID()).name("Draft").isPublished(false).build();

        when(contextRepository.findById(ctxId)).thenReturn(Optional.of(ctx));
        when(contentAccessPolicy.canView(ctx, "USER")).thenReturn(true);
        when(characterRepository.findByContextIdOrderByNameAsc(ctxId, true, false))
                .thenReturn(List.of(visible, hidden));
        when(contentAccessPolicy.canView(visible, "USER")).thenReturn(true);
        when(contentAccessPolicy.canView(hidden, "USER")).thenReturn(false);

        List<CharacterResponse> result = characterService.getCharactersByContext(ctxId.toString(), "USER");

        assertThat(result).hasSize(1);
        assertThat(result.get(0).getName()).isEqualTo("Le Loi");
    }

    // ── createCharacter & resolveContexts ───────────────────────────────────

    @Test
    void createCharacterRejectsBothContextIdAndContextIds() {
        CreateCharacterRequest request = CreateCharacterRequest.builder()
                .name("Nguyen Trai")
                .background("Scholar")
                .contextId(UUID.randomUUID().toString())
                .contextIds(List.of(UUID.randomUUID().toString()))
                .build();

        when(characterRepository.existsByNameIgnoreCaseAndSchoolIsNull("Nguyen Trai")).thenReturn(false);

        assertThatThrownBy(() -> characterService.createCharacter(request, UUID.randomUUID().toString()))
                .isInstanceOf(InvalidRequestException.class)
                .hasMessageContaining("không phải cả hai");
    }

    @Test
    void createCharacterThrowsWhenDeprecatedContextIdMissingInDb() {
        UUID missingCtxId = UUID.randomUUID();
        CreateCharacterRequest request = CreateCharacterRequest.builder()
                .name("Nguyen Trai")
                .background("Scholar")
                .contextId(missingCtxId.toString())
                .build();

        when(characterRepository.existsByNameIgnoreCaseAndSchoolIsNull("Nguyen Trai")).thenReturn(false);
        when(contextRepository.findAllById(List.of(missingCtxId))).thenReturn(List.of());

        assertThatThrownBy(() -> characterService.createCharacter(request, UUID.randomUUID().toString()))
                .isInstanceOf(ResourceNotFoundException.class)
                .hasMessageContaining(missingCtxId.toString());
    }

    @Test
    void createCharacterThrowsWhenUserNotFoundOrRoleNull() {
        UUID userId = UUID.randomUUID();
        CreateCharacterRequest request = CreateCharacterRequest.builder()
                .name("Ly Thuong Kiet")
                .background("General")
                .build();

        when(characterRepository.existsByNameIgnoreCaseAndSchoolIsNull("Ly Thuong Kiet")).thenReturn(false);
        when(userRepository.findById(userId)).thenReturn(Optional.empty());

        assertThatThrownBy(() -> characterService.createCharacter(request, userId.toString()))
                .isInstanceOf(ResourceNotFoundException.class);

        User rolelessUser = User.builder().uid(userId).userName("u").role(null).build();
        when(userRepository.findById(userId)).thenReturn(Optional.of(rolelessUser));

        assertThatThrownBy(() -> characterService.createCharacter(request, userId.toString()))
                .isInstanceOf(InvalidRequestException.class)
                .hasMessageContaining("không có quyền tạo");
    }

    @Test
    void createCharacterResolvesContextIdsAndNormalizesVoiceAndPronouns() {
        UUID userId = UUID.randomUUID();
        UUID ctxId = UUID.randomUUID();
        HistoricalContext ctx = HistoricalContext.builder().contextId(ctxId).name("Chien thang Nhu Nguyet").build();
        User staff = User.builder().uid(userId).userName("sysadmin").role(UserRole.SYSTEM_ADMIN).build();

        CreateCharacterRequest request = CreateCharacterRequest.builder()
                .name("Ly Thuong Kiet")
                .title("Thai uy")
                .background("General of Ly dynasty")
                .personality("Decisive")
                .voiceId("Thiện Minh")
                .selfPronoun("  ta  ")
                .addressPronoun("  ngươi  ")
                .bornYear(1019)
                .bornMonth(1)
                .bornDay(2)
                .isBornBc(false)
                .deathYear(1105)
                .deathMonth(6)
                .deathDay(3)
                .isDeathBc(false)
                .isPublished(null)
                .contextIds(Arrays.asList(ctxId.toString(), "  ", null))
                .build();

        when(characterRepository.existsByNameIgnoreCaseAndSchoolIsNull("Ly Thuong Kiet")).thenReturn(false);
        when(contextRepository.findAllById(List.of(ctxId))).thenReturn(List.of(ctx));
        when(userRepository.findById(userId)).thenReturn(Optional.of(staff));
        when(characterRepository.save(any(Character.class))).thenAnswer(inv -> {
            Character c = inv.getArgument(0);
            c.setCharacterId(UUID.randomUUID());
            return c;
        });

        CharacterResponse response = characterService.createCharacter(request, userId.toString());

        assertThat(response.getIsPublished()).isFalse();
        assertThat(response.getStatus()).isEqualTo(ContentStatus.DRAFT);
        assertThat(response.getVoiceId()).isEqualTo("Thiện Minh");
        assertThat(response.getSelfPronoun()).isEqualTo("ta");
        assertThat(response.getAddressPronoun()).isEqualTo("ngươi");
        assertThat(response.getContexts()).hasSize(1);
    }

    // ── updateCharacter ─────────────────────────────────────────────────────

    @Test
    void updateCharacterRejectsNotFoundNonStaffSchoolAndDuplicateName() {
        UUID id = UUID.randomUUID();
        UpdateCharacterRequest req = UpdateCharacterRequest.builder().name("New Name").build();

        when(characterRepository.findById(id)).thenReturn(Optional.empty());
        assertThatThrownBy(() -> characterService.updateCharacter(id.toString(), req, "u1", "CONTENT_ADMIN"))
                .isInstanceOf(ResourceNotFoundException.class);

        Character existing = Character.builder().characterId(id).name("Old").build();
        when(characterRepository.findById(id)).thenReturn(Optional.of(existing));

        assertThatThrownBy(() -> characterService.updateCharacter(id.toString(), req, "u1", "USER"))
                .isInstanceOf(InvalidRequestException.class);

        existing.setSchool(School.builder().id(UUID.randomUUID()).name("S1").schoolCode("S1").build());
        assertThatThrownBy(() -> characterService.updateCharacter(id.toString(), req, "u1", "CONTENT_ADMIN"))
                .isInstanceOf(ForbiddenException.class);

        existing.setSchool(null);
        when(characterRepository.existsByNameIgnoreCaseAndSchoolIsNullAndCharacterIdNot("New Name", id)).thenReturn(true);
        assertThatThrownBy(() -> characterService.updateCharacter(id.toString(), req, "u1", "CONTENT_ADMIN"))
                .isInstanceOf(InvalidRequestException.class)
                .hasMessageContaining("Tên nhân vật đã tồn tại");
    }

    @Test
    void updateCharacterAppliesAllProvidedFieldsAndIgnoresNullOrBlankFields() {
        UUID id = UUID.randomUUID();
        Character existing = Character.builder()
                .characterId(id)
                .name("Old Name")
                .background("Old BG")
                .isPublished(false)
                .build();

        UpdateCharacterRequest fullReq = UpdateCharacterRequest.builder()
                .name("Updated Name")
                .title("New Title")
                .background("New BG")
                .imageUrl("https://img.example.com/a.png")
                .modelUrl("https://cdn.example.com/a.glb")
                .personality("Calm")
                .voiceId("Hải Đăng")
                .selfPronoun("tôi")
                .addressPronoun("bạn")
                .bornYear(1900)
                .bornMonth(5)
                .bornDay(19)
                .isBornBc(false)
                .deathYear(1969)
                .deathMonth(9)
                .deathDay(2)
                .isDeathBc(false)
                .isPublished(true)
                .build();

        when(characterRepository.findById(id)).thenReturn(Optional.of(existing));
        when(characterRepository.existsByNameIgnoreCaseAndSchoolIsNullAndCharacterIdNot("Updated Name", id)).thenReturn(false);
        when(characterRepository.save(any(Character.class))).thenAnswer(inv -> inv.getArgument(0));

        CharacterResponse updated = characterService.updateCharacter(id.toString(), fullReq, "u1", "ADMIN");

        assertThat(updated.getName()).isEqualTo("Updated Name");
        assertThat(updated.getTitle()).isEqualTo("New Title");
        assertThat(updated.getBackground()).isEqualTo("New BG");
        assertThat(updated.getImageUrl()).isEqualTo("https://img.example.com/a.png");
        assertThat(updated.getModelUrl()).isEqualTo("https://cdn.example.com/a.glb");
        assertThat(updated.getPersonality()).isEqualTo("Calm");
        assertThat(updated.getVoiceId()).isEqualTo("Hải Đăng");
        assertThat(updated.getSelfPronoun()).isEqualTo("tôi");
        assertThat(updated.getAddressPronoun()).isEqualTo("bạn");
        assertThat(updated.getBornYear()).isEqualTo(1900);
        assertThat(updated.getDeathYear()).isEqualTo(1969);
        assertThat(updated.getIsPublished()).isTrue();

        // Blank/null fields must leave existing values intact
        UpdateCharacterRequest blankReq = UpdateCharacterRequest.builder().name("   ").background("   ").build();
        CharacterResponse untouched = characterService.updateCharacter(id.toString(), blankReq, "u1", "ADMIN");
        assertThat(untouched.getName()).isEqualTo("Updated Name");
        assertThat(untouched.getBackground()).isEqualTo("New BG");
    }

    // ── deleteCharacter ─────────────────────────────────────────────────────

    @Test
    void deleteCharacterValidatesPermissionsAndDeletes() {
        UUID id = UUID.randomUUID();
        when(characterRepository.findById(id)).thenReturn(Optional.empty());
        assertThatThrownBy(() -> characterService.deleteCharacter(id.toString(), "u1", "ADMIN"))
                .isInstanceOf(ResourceNotFoundException.class);

        Character character = Character.builder().characterId(id).name("Char").build();
        when(characterRepository.findById(id)).thenReturn(Optional.of(character));

        assertThatThrownBy(() -> characterService.deleteCharacter(id.toString(), "u1", "TEACHER"))
                .isInstanceOf(InvalidRequestException.class);

        character.setSchool(School.builder().id(UUID.randomUUID()).name("S").schoolCode("S").build());
        assertThatThrownBy(() -> characterService.deleteCharacter(id.toString(), "u1", "ADMIN"))
                .isInstanceOf(ForbiddenException.class);

        character.setSchool(null);
        characterService.deleteCharacter(id.toString(), "u1", "CONTENT_ADMIN");
        verify(characterRepository).delete(character);
    }

    // ── softDeleteCharacter ─────────────────────────────────────────────────

    @Test
    void softDeleteCharacterValidatesPermissionsAndSchoolOwnership() {
        UUID id = UUID.randomUUID();
        when(characterRepository.findById(id)).thenReturn(Optional.empty());
        assertThatThrownBy(() -> characterService.softDeleteCharacter(id.toString(), "u1", "ADMIN"))
                .isInstanceOf(ResourceNotFoundException.class);

        Character character = Character.builder().characterId(id).name("Char").build();
        when(characterRepository.findById(id)).thenReturn(Optional.of(character));

        assertThatThrownBy(() -> characterService.softDeleteCharacter(id.toString(), "u1", "CUSTOMER"))
                .isInstanceOf(InvalidRequestException.class);

        character.setSchool(School.builder().id(UUID.randomUUID()).name("S").schoolCode("S").build());
        assertThatThrownBy(() -> characterService.softDeleteCharacter(id.toString(), "u1", "ADMIN"))
                .isInstanceOf(ForbiddenException.class);
    }

    @Test
    void softDeleteCharacterCascadesToDocumentsSessionsMessagesAndAssignments() {
        UUID id = UUID.randomUUID();
        LocalDateTime earlier = LocalDateTime.of(2025, 1, 1, 0, 0);

        Document activeDoc = Document.builder().docId(UUID.randomUUID()).deletedAt(null).build();
        Document alreadyDeletedDoc = Document.builder().docId(UUID.randomUUID()).deletedAt(earlier).build();

        Message activeMsg = Message.builder().messageId(UUID.randomUUID()).content("hi").isFromAi(false).deletedAt(null).build();
        Message alreadyDeletedMsg = Message.builder().messageId(UUID.randomUUID()).content("old").isFromAi(true).deletedAt(earlier).build();

        ChatSession activeSession = ChatSession.builder()
                .sessionId(UUID.randomUUID())
                .deletedAt(null)
                .messages(new ArrayList<>(List.of(activeMsg, alreadyDeletedMsg)))
                .build();
        ChatSession sessionWithNullMessages = ChatSession.builder()
                .sessionId(UUID.randomUUID())
                .deletedAt(null)
                .messages(null)
                .build();
        ChatSession alreadyDeletedSession = ChatSession.builder()
                .sessionId(UUID.randomUUID())
                .deletedAt(earlier)
                .build();

        Character character = Character.builder()
                .characterId(id)
                .name("Tran Quoc Toan")
                .chatSessions(new ArrayList<>(List.of(activeSession, sessionWithNullMessages, alreadyDeletedSession)))
                .build();

        when(characterRepository.findById(id)).thenReturn(Optional.of(character));
        when(documentRepository.findByEntityIdAndEntityTypeOrderByUploadDateDesc(id, EntityType.CHARACTER, true))
                .thenReturn(List.of(activeDoc, alreadyDeletedDoc));

        characterService.softDeleteCharacter(id.toString(), "u1", "SYSTEM_ADMIN");

        assertThat(character.getDeletedAt()).isNotNull();
        assertThat(activeDoc.getDeletedAt()).isEqualTo(character.getDeletedAt());
        assertThat(alreadyDeletedDoc.getDeletedAt()).isEqualTo(earlier);
        assertThat(activeSession.getDeletedAt()).isEqualTo(character.getDeletedAt());
        assertThat(activeMsg.getDeletedAt()).isEqualTo(character.getDeletedAt());
        assertThat(alreadyDeletedMsg.getDeletedAt()).isEqualTo(earlier);
        assertThat(sessionWithNullMessages.getDeletedAt()).isEqualTo(character.getDeletedAt());
        assertThat(alreadyDeletedSession.getDeletedAt()).isEqualTo(earlier);

        verify(characterRepository).save(character);
        verify(cascadeSoftDeleteHelper).softDeleteAssignmentsByTypeAndTarget(
                eq(AssignmentType.AI_CHAT_ROLEPLAY), eq(id), eq(character.getDeletedAt()));
    }

    @Test
    void softDeleteCharacterHandlesNullChatSessionsAndNullCascadeHelper() {
        UUID id = UUID.randomUUID();
        Character character = Character.builder().characterId(id).name("Minimal").chatSessions(null).build();
        ReflectionTestUtils.setField(characterService, "cascadeSoftDeleteHelper", null);

        when(characterRepository.findById(id)).thenReturn(Optional.of(character));
        when(documentRepository.findByEntityIdAndEntityTypeOrderByUploadDateDesc(id, EntityType.CHARACTER, true))
                .thenReturn(List.of());

        characterService.softDeleteCharacter(id.toString(), "u1", "CONTENT_ADMIN");

        assertThat(character.getDeletedAt()).isNotNull();
        verify(characterRepository).save(character);
    }

    // ── getDeletedCharacters, restoreCharacter, permanentDeleteCharacter ────

    @Test
    void getDeletedCharactersReturnsInactiveStatus() {
        Character deleted = Character.builder()
                .characterId(UUID.randomUUID())
                .name("Deleted Char")
                .isPublished(true)
                .deletedAt(LocalDateTime.now())
                .build();
        when(characterRepository.findAllDeleted()).thenReturn(List.of(deleted));

        List<CharacterResponse> result = characterService.getDeletedCharacters();

        assertThat(result).hasSize(1);
        assertThat(result.get(0).getStatus()).isEqualTo(ContentStatus.INACTIVE);
    }

    @Test
    void restoreCharacterSucceedsOrThrowsWhenNotFound() {
        UUID id = UUID.randomUUID();
        when(characterRepository.restoreById(id)).thenReturn(1);
        characterService.restoreCharacter(id.toString());
        verify(characterRepository).restoreById(id);

        when(characterRepository.restoreById(id)).thenReturn(0);
        assertThatThrownBy(() -> characterService.restoreCharacter(id.toString()))
                .isInstanceOf(ResourceNotFoundException.class);
    }

    @Test
    void permanentDeleteCharacterDelegatesToDeleteById() {
        UUID id = UUID.randomUUID();
        characterService.permanentDeleteCharacter(id.toString());
        verify(characterRepository).deleteById(id);
    }

    // ── addContextToCharacter, removeContextFromCharacter, getContextsOfCharacter

    @Test
    void addContextToCharacterHandlesValidationIdempotencyAndSuccess() {
        UUID charId = UUID.randomUUID();
        UUID ctxId = UUID.randomUUID();
        School school = School.builder().id(UUID.randomUUID()).name("S").schoolCode("S").build();

        assertThatThrownBy(() -> characterService.addContextToCharacter(charId.toString(), ctxId.toString(), "u1", "USER"))
                .isInstanceOf(InvalidRequestException.class);

        when(characterRepository.findById(charId)).thenReturn(Optional.empty());
        assertThatThrownBy(() -> characterService.addContextToCharacter(charId.toString(), ctxId.toString(), "u1", "ADMIN"))
                .isInstanceOf(ResourceNotFoundException.class);

        Character character = Character.builder().characterId(charId).name("C").historicalContexts(new HashSet<>()).build();
        when(characterRepository.findById(charId)).thenReturn(Optional.of(character));
        when(contextRepository.findById(ctxId)).thenReturn(Optional.empty());
        assertThatThrownBy(() -> characterService.addContextToCharacter(charId.toString(), ctxId.toString(), "u1", "ADMIN"))
                .isInstanceOf(ResourceNotFoundException.class);

        HistoricalContext context = HistoricalContext.builder().contextId(ctxId).name("Ctx").school(school).build();
        when(contextRepository.findById(ctxId)).thenReturn(Optional.of(context));
        assertThatThrownBy(() -> characterService.addContextToCharacter(charId.toString(), ctxId.toString(), "u1", "ADMIN"))
                .isInstanceOf(ForbiddenException.class);

        context.setSchool(null);
        character.setSchool(school);
        assertThatThrownBy(() -> characterService.addContextToCharacter(charId.toString(), ctxId.toString(), "u1", "ADMIN"))
                .isInstanceOf(ForbiddenException.class);

        // Success link
        character.setSchool(null);
        characterService.addContextToCharacter(charId.toString(), ctxId.toString(), "u1", "ADMIN");
        assertThat(character.getHistoricalContexts()).contains(context);
        verify(characterRepository).save(character);

        // Already linked -> early return, no extra save
        characterService.addContextToCharacter(charId.toString(), ctxId.toString(), "u1", "ADMIN");
        verify(characterRepository).save(character);
    }

    @Test
    void removeContextFromCharacterHandlesValidationMissingLinkAndSuccess() {
        UUID charId = UUID.randomUUID();
        UUID ctxId = UUID.randomUUID();
        School school = School.builder().id(UUID.randomUUID()).name("S").schoolCode("S").build();

        assertThatThrownBy(() -> characterService.removeContextFromCharacter(charId.toString(), ctxId.toString(), "u1", "USER"))
                .isInstanceOf(InvalidRequestException.class);

        when(characterRepository.findById(charId)).thenReturn(Optional.empty());
        assertThatThrownBy(() -> characterService.removeContextFromCharacter(charId.toString(), ctxId.toString(), "u1", "ADMIN"))
                .isInstanceOf(ResourceNotFoundException.class);

        Character character = Character.builder().characterId(charId).name("C").historicalContexts(new HashSet<>()).build();
        when(characterRepository.findById(charId)).thenReturn(Optional.of(character));
        when(contextRepository.findById(ctxId)).thenReturn(Optional.empty());
        assertThatThrownBy(() -> characterService.removeContextFromCharacter(charId.toString(), ctxId.toString(), "u1", "ADMIN"))
                .isInstanceOf(ResourceNotFoundException.class);

        HistoricalContext context = HistoricalContext.builder().contextId(ctxId).name("Ctx").school(school).build();
        when(contextRepository.findById(ctxId)).thenReturn(Optional.of(context));
        assertThatThrownBy(() -> characterService.removeContextFromCharacter(charId.toString(), ctxId.toString(), "u1", "ADMIN"))
                .isInstanceOf(ForbiddenException.class);

        context.setSchool(null);
        // Not linked -> ResourceNotFoundException
        assertThatThrownBy(() -> characterService.removeContextFromCharacter(charId.toString(), ctxId.toString(), "u1", "ADMIN"))
                .isInstanceOf(ResourceNotFoundException.class)
                .hasMessageContaining("liên kết");

        // Linked -> removes and saves
        character.getHistoricalContexts().add(context);
        characterService.removeContextFromCharacter(charId.toString(), ctxId.toString(), "u1", "ADMIN");
        assertThat(character.getHistoricalContexts()).doesNotContain(context);
        verify(characterRepository).save(character);
    }

    @Test
    void getContextsOfCharacterFiltersAndSortsCaseInsensitively() {
        UUID charId = UUID.randomUUID();
        HistoricalContext zCtx = HistoricalContext.builder().contextId(UUID.randomUUID()).name("Zeta").build();
        HistoricalContext aCtx = HistoricalContext.builder().contextId(UUID.randomUUID()).name("alpha").build();
        HistoricalContext hiddenCtx = HistoricalContext.builder().contextId(UUID.randomUUID()).name("Hidden").build();

        Character character = Character.builder()
                .characterId(charId)
                .name("Hero")
                .historicalContexts(new HashSet<>(Set.of(zCtx, aCtx, hiddenCtx)))
                .build();

        when(characterRepository.findById(charId)).thenReturn(Optional.of(character));
        when(contentAccessPolicy.canView(character, "USER")).thenReturn(true);
        when(contentAccessPolicy.canView(zCtx, "USER")).thenReturn(true);
        when(contentAccessPolicy.canView(aCtx, "USER")).thenReturn(true);
        when(contentAccessPolicy.canView(hiddenCtx, "USER")).thenReturn(false);

        List<CharacterResponse.ContextInfo> result = characterService.getContextsOfCharacter(charId.toString(), "USER");

        assertThat(result).extracting(CharacterResponse.ContextInfo::getName).containsExactly("alpha", "Zeta");
    }
}
