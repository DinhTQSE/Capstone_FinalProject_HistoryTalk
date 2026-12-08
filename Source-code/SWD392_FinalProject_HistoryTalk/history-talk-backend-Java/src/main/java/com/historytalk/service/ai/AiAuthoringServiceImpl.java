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
import com.historytalk.service.chat.ChatTokenCharger;
import com.historytalk.service.school.token.DailyTokenAllowanceService;
import com.historytalk.entity.enums.UserRole;
import com.historytalk.utils.SecurityUtils;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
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
 *
 * Drafting spends AI tokens like a chat does: a teacher's draft is checked against their daily allowance before it
 * starts and charged (daily usage and the school pool, via {@link ChatTokenCharger}) with the tokens the AI service
 * reports in the result. A long draft is charged once, to the teacher who started it, when its finished result is
 * first read. Content admins are not charged.
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class AiAuthoringServiceImpl implements AiAuthoringService {

    private static final Pattern JOB_ID = Pattern.compile("[0-9a-f]{32}");
    private static final int MAX_TRACKED_JOBS = 10_000;
    private static final int COMPLETION_TOKEN_DIVISOR = 5;

    private final AiServiceClient aiServiceClient;
    private final HistoricalContextRepository contextRepository;
    private final CharacterRepository characterRepository;
    private final UserRepository userRepository;
    private final ObjectMapper objectMapper;
    private final TransactionTemplate transactionTemplate;
    private final DailyTokenAllowanceService dailyTokenAllowanceService;
    private final ChatTokenCharger chatTokenCharger;
    private final com.historytalk.security.ContentAccessPolicy contentAccessPolicy;
    private final ConcurrentHashMap<String, String> jobOwners = new ConcurrentHashMap<>();
    /** Jobs already charged, so polling a finished job again never charges twice. */
    private final Set<String> chargedJobs = ConcurrentHashMap.newKeySet();

    @Override
    public AuthoringResponse generateStory(ObjectNode body) {
        verifyTokensBeforeDraft();
        return chargeSynchronousResult(trackJobOwner(forward("POST", "/v1/ai/story/generate", withContextAndCharacters(body))));
    }

    @Override
    public AuthoringResponse planBattleMap(ObjectNode body) {
        verifyTokensBeforeDraft();
        return chargeSynchronousResult(trackJobOwner(forward("POST", "/v1/ai/battle-map/plan", withContextAndCharacters(body))));
    }

    @Override
    public AuthoringResponse locateAnchors(ObjectNode body) {
        verifyTokensBeforeDraft();
        return chargeSynchronousResult(trackJobOwner(forward("POST", "/v1/ai/battle-map/locate-anchors", body)));
    }

    @Override
    public AuthoringResponse getJob(String jobId) {
        String validId = checkedJobId(jobId);
        assertCanAccessJob(validId);
        AuthoringResponse response = aiServiceClient.forwardAuthoring("GET", "/v1/ai/jobs/" + validId, null);
        chargeFinishedJob(validId, response);
        return response;
    }

    // ── Tokens ──

    /** A teacher out of tokens for today (or whose school's pool is empty) cannot start a draft. */
    private void verifyTokensBeforeDraft() {
        if (!"TEACHER".equalsIgnoreCase(SecurityUtils.getRoleName())) {
            return;
        }
        UUID uid = callerUid();
        if (uid == null) {
            return;
        }
        transactionTemplate.executeWithoutResult(status -> userRepository.findByIdForUpdate(uid)
                .filter(u -> u.getRole() == UserRole.TEACHER)
                .ifPresent(dailyTokenAllowanceService::verifyAndPrepareDailyAllowance));
    }

    /** A synchronous draft (continue, rewrite, a quiz…) carries its token usage in the response itself. */
    private AuthoringResponse chargeSynchronousResult(AuthoringResponse response) {
        JsonNode data = dataOf(response);
        if (data != null) {
            charge(callerUid(), totalTokens(data));
        }
        return response;
    }

    /** A long draft is charged to whoever started it, once, when its finished result is first read. */
    private void chargeFinishedJob(String jobId, AuthoringResponse response) {
        JsonNode data = dataOf(response);
        if (data == null || !"succeeded".equals(data.path("status").asText())) {
            return;
        }
        int tokens = totalTokens(data.path("result"));
        String owner = jobOwners.get(jobId);
        if (tokens <= 0 || owner == null || !chargedJobs.add(jobId)) {
            return;
        }
        try {
            charge(UUID.fromString(owner), tokens);
        } catch (RuntimeException e) {
            // Let a later poll try again rather than lose the charge.
            chargedJobs.remove(jobId);
            throw e;
        }
    }

    /** Only teachers (and any other role the chat charges) pay; content admins are left alone by the charger. */
    private void charge(UUID uid, int tokens) {
        if (uid == null || tokens <= 0) {
            return;
        }
        transactionTemplate.executeWithoutResult(status -> userRepository.findByIdForUpdate(uid)
                .filter(u -> u.getRole() == UserRole.TEACHER)
                .ifPresent(u -> {
                    chatTokenCharger.charge(u, tokens);
                    log.info("Charged {} AI authoring tokens to teacher {}", tokens, uid);
                }));
    }

    /** The AI service wraps its payload as {"success":…, "data":{…}}; a bare object is read as is. */
    private JsonNode dataOf(AuthoringResponse response) {
        if (response == null || response.status() >= 400 || response.body() == null || response.body().isBlank()) {
            return null;
        }
        try {
            JsonNode node = objectMapper.readTree(response.body());
            return node.has("data") ? node.get("data") : node;
        } catch (Exception e) {
            return null;
        }
    }

    /** Prompt tokens arrive already scaled to a tenth; a draft's output is long, so it is charged a fifth. */
    private static int totalTokens(JsonNode payload) {
        if (payload == null) {
            return 0;
        }
        JsonNode usage = payload.path("tokenUsage");
        long total = usage.path("promptTokens").asLong(0)
                + usage.path("completionTokens").asLong(0) / COMPLETION_TOKEN_DIVISOR;
        return (int) Math.min(Math.max(total, 0), Integer.MAX_VALUE);
    }

    private static UUID callerUid() {
        String id = SecurityUtils.getUserId();
        try {
            return id == null ? null : UUID.fromString(id);
        } catch (IllegalArgumentException e) {
            return null;
        }
    }

    @Override
    public AuthoringResponse cancelJob(String jobId) {
        String validId = checkedJobId(jobId);
        assertCanAccessJob(validId);
        AuthoringResponse response = aiServiceClient.forwardAuthoring("DELETE", "/v1/ai/jobs/" + validId, null);
        jobOwners.remove(validId);
        chargedJobs.remove(validId);
        return response;
    }

    private AuthoringResponse trackJobOwner(AuthoringResponse response) {
        String callerId = SecurityUtils.getUserId();
        if (response == null || callerId == null || response.body() == null || response.body().isBlank()) {
            return response;
        }
        try {
            JsonNode node = objectMapper.readTree(response.body());
            // The AI service answers {"success":true,"data":{"jobId":…}}; older shapes put it at the top.
            JsonNode holder = node.has("data") ? node.get("data") : node;
            String jobId = holder.path("jobId").asText(holder.path("job_id").asText(""));
            if (JOB_ID.matcher(jobId).matches()) {
                if (jobOwners.size() >= MAX_TRACKED_JOBS) {
                    jobOwners.clear();
                    chargedJobs.clear();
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
            java.util.function.Predicate<HistoricalContext> visibleContext =
                    contentAccessPolicy.contextFilter(SecurityUtils.getRoleName());
            for (Character character : characters) {
                characterIds.add(character.getCharacterId().toString());
                characterData.add(objectMapper.valueToTree(AiServiceClient.buildCharacterPayload(character, visibleContext)));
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
