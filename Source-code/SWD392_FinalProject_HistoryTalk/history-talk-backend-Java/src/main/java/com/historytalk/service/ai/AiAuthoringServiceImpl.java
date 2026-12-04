package com.historytalk.service.ai;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.historytalk.entity.character.Character;
import com.historytalk.entity.historicalContext.HistoricalContext;
import com.historytalk.entity.school.School;
import com.historytalk.entity.user.User;
import com.historytalk.exception.ForbiddenException;
import com.historytalk.exception.InvalidRequestException;
import com.historytalk.exception.ResourceNotFoundException;
import com.historytalk.repository.CharacterRepository;
import com.historytalk.repository.HistoricalContextRepository;
import com.historytalk.repository.UserRepository;
import com.historytalk.service.chat.AiServiceClient;
import com.historytalk.service.chat.AiServiceClient.AuthoringResponse;
import com.historytalk.utils.SecurityUtils;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionTemplate;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.regex.Pattern;

/**
 * Drafts take seconds to minutes, so the database is only read in a short transaction before the AI call.
 */
@Service
@RequiredArgsConstructor
public class AiAuthoringServiceImpl implements AiAuthoringService {

    private static final Pattern JOB_ID = Pattern.compile("[0-9a-f]{32}");
    private static final int MAX_TRACKED_JOBS = 10_000;

    private final AiServiceClient aiServiceClient;
    private final HistoricalContextRepository contextRepository;
    private final CharacterRepository characterRepository;
    private final UserRepository userRepository;
    private final ObjectMapper objectMapper;
    private final TransactionTemplate transactionTemplate;
    private final ConcurrentHashMap<String, String> jobOwners = new ConcurrentHashMap<>();

    @Override
    public AuthoringResponse generateStory(ObjectNode body) {
        return trackJobOwner(forward("POST", "/v1/ai/story/generate", withContextAndCharacters(body)));
    }

    @Override
    public AuthoringResponse planBattleMap(ObjectNode body) {
        return trackJobOwner(forward("POST", "/v1/ai/battle-map/plan", withContextAndCharacters(body)));
    }

    @Override
    public AuthoringResponse locateAnchors(ObjectNode body) {
        return trackJobOwner(forward("POST", "/v1/ai/battle-map/locate-anchors", body));
    }

    @Override
    public AuthoringResponse getJob(String jobId) {
        String validId = checkedJobId(jobId);
        assertCanAccessJob(validId);
        return aiServiceClient.forwardAuthoring("GET", "/v1/ai/jobs/" + validId, null);
    }

    @Override
    public AuthoringResponse cancelJob(String jobId) {
        String validId = checkedJobId(jobId);
        assertCanAccessJob(validId);
        AuthoringResponse response = aiServiceClient.forwardAuthoring("DELETE", "/v1/ai/jobs/" + validId, null);
        jobOwners.remove(validId);
        return response;
    }

    private AuthoringResponse trackJobOwner(AuthoringResponse response) {
        String callerId = SecurityUtils.getUserId();
        if (response == null || callerId == null || response.body() == null || response.body().isBlank()) {
            return response;
        }
        try {
            JsonNode node = objectMapper.readTree(response.body());
            String jobId = node.path("jobId").asText(node.path("job_id").asText(""));
            if (JOB_ID.matcher(jobId).matches()) {
                if (jobOwners.size() >= MAX_TRACKED_JOBS) {
                    jobOwners.clear();
                }
                jobOwners.put(jobId, callerId);
            }
        } catch (Exception ignored) {
            // Non-JSON or synchronous response — nothing to track
        }
        return response;
    }

    private void assertCanAccessJob(String jobId) {
        if ("CONTENT_ADMIN".equalsIgnoreCase(SecurityUtils.getRoleName())) {
            return;
        }
        String callerId = SecurityUtils.getUserId();
        String ownerId = jobOwners.get(jobId);
        if (callerId == null || ownerId == null || !ownerId.equals(callerId)) {
            throw new ForbiddenException("Bạn không có quyền truy cập hoặc hủy tiến trình AI này.");
        }
    }

    private AuthoringResponse forward(String method, String path, ObjectNode body) {
        return aiServiceClient.forwardAuthoring(method, path, body.toString());
    }

    private String checkedJobId(String jobId) {
        if (jobId == null || !JOB_ID.matcher(jobId).matches()) {
            throw new InvalidRequestException("jobId không hợp lệ.");
        }
        return jobId;
    }

    /**
     * The AI service writes from documents of the context and its characters. Sending the data from here lets
     * drafts of unpublished contexts work, which the AI service cannot read on its own.
     */
    private ObjectNode withContextAndCharacters(ObjectNode body) {
        UUID contextId = parseId(body.path("contextId").asText(null), "contextId");

        return transactionTemplate.execute(status -> {
            HistoricalContext context = contextRepository.findById(contextId)
                    .filter(c -> c.getDeletedAt() == null)
                    .orElseThrow(() -> new ResourceNotFoundException("Không tìm thấy bối cảnh."));
            boolean isContentAdmin = "CONTENT_ADMIN".equalsIgnoreCase(SecurityUtils.getRoleName());
            UUID callerSchoolId = isContentAdmin ? null : resolveCallerSchoolId();
            checkContextAccess(context, callerSchoolId, isContentAdmin);

            List<Character> characters = selectCharacters(
                    contextId,
                    requestedCharacterIds(body),
                    optionalId(body.path("narratorId").asText(null), "narratorId"),
                    callerSchoolId,
                    isContentAdmin);
            ArrayNode characterIds = body.putArray("characterIds");
            ArrayNode characterData = body.putArray("characterData");
            for (Character character : characters) {
                characterIds.add(character.getCharacterId().toString());
                characterData.add(objectMapper.valueToTree(AiServiceClient.buildCharacterPayload(character)));
            }
            body.set("contextData", objectMapper.valueToTree(contextData(context)));
            return body;
        });
    }

    private Set<UUID> requestedCharacterIds(ObjectNode body) {
        Set<UUID> ids = new LinkedHashSet<>();
        JsonNode requested = body.path("characterIds");
        if (requested.isArray()) {
            requested.forEach(id -> ids.add(parseId(id.asText(null), "characterIds")));
        }
        return ids;
    }

    private UUID optionalId(String value, String field) {
        return value == null || value.isBlank() ? null : parseId(value, field);
    }

    /**
     * By default everyone linked to the context may appear, otherwise only the requested characters.
     * The narrator always may. Every character must pass tenant & publication checks for teachers.
     */
    private List<Character> selectCharacters(
            UUID contextId, Set<UUID> requested, UUID narratorId, UUID callerSchoolId, boolean isContentAdmin) {
        Set<UUID> wanted = new LinkedHashSet<>(requested);
        List<Character> characters = new ArrayList<>();
        if (requested.isEmpty()) {
            characterRepository.findByContextIdOrderByNameAsc(contextId, true, false).stream()
                    .filter(c -> canTeacherUseCharacter(c, callerSchoolId, isContentAdmin))
                    .forEach(characters::add);
        }
        if (narratorId != null && characters.stream().noneMatch(c -> narratorId.equals(c.getCharacterId()))) {
            wanted.add(narratorId);
        }
        if (!wanted.isEmpty()) {
            List<Character> found = characterRepository.findAllById(wanted).stream()
                    .filter(c -> c.getDeletedAt() == null)
                    .filter(c -> canTeacherUseCharacter(c, callerSchoolId, isContentAdmin))
                    .toList();
            if (found.size() < wanted.size()) {
                throw new ResourceNotFoundException("Không tìm thấy nhân vật đã chọn.");
            }
            characters.addAll(found);
        }
        return characters;
    }

    private UUID resolveCallerSchoolId() {
        String uid = SecurityUtils.getUserId();
        if (uid == null) {
            return null;
        }
        User user = userRepository.findById(UUID.fromString(uid))
                .orElseThrow(() -> new ResourceNotFoundException("Không tìm thấy người dùng"));
        return user.getSchool() != null ? user.getSchool().getId() : null;
    }

    /**
     * A teacher drafts only for local contexts of their own school (or published global contexts);
     * content admins draft for any non-deleted context.
     */
    private void checkContextAccess(HistoricalContext context, UUID callerSchoolId, boolean isContentAdmin) {
        if (isContentAdmin) {
            return;
        }
        School school = context.getSchool();
        if (school == null) {
            if (!Boolean.TRUE.equals(context.getIsPublished())) {
                throw new ResourceNotFoundException("Không tìm thấy bối cảnh.");
            }
            return;
        }
        if (callerSchoolId == null || !Objects.equals(callerSchoolId, school.getId())) {
            throw new ResourceNotFoundException("Không tìm thấy bối cảnh.");
        }
    }

    private boolean canTeacherUseCharacter(Character character, UUID callerSchoolId, boolean isContentAdmin) {
        if (isContentAdmin) {
            return true;
        }
        School school = character.getSchool();
        if (school == null) {
            return Boolean.TRUE.equals(character.getIsPublished());
        }
        return callerSchoolId != null && Objects.equals(callerSchoolId, school.getId());
    }

    private Map<String, Object> contextData(HistoricalContext context) {
        Map<String, Object> data = new LinkedHashMap<>();
        data.put("contextId", context.getContextId().toString());
        data.put("name", context.getName());
        data.put("description", context.getDescription() != null ? context.getDescription() : "");
        data.put("era", context.getEra() != null ? context.getEra().name() : null);
        data.put("year", context.getYear());
        data.put("startYear", context.getStartYear());
        data.put("endYear", context.getEndYear());
        data.put("isBC", context.getIsBC());
        data.put("location", context.getLocation());
        return data;
    }

    private UUID parseId(String value, String field) {
        try {
            return UUID.fromString(value);
        } catch (IllegalArgumentException | NullPointerException e) {
            throw new InvalidRequestException(field + " không hợp lệ.");
        }
    }
}
