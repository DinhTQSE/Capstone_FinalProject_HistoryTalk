package com.historytalk.service.historicalContext;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.historytalk.exception.InvalidRequestException;

import java.nio.charset.StandardCharsets;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * The storyScript ("kịch bản kể chuyện", visual novel) contract shared by global contexts and teachers' local contexts:
 * { version: 1, title, narratorId, status: draft|published, updatedAt, nodes[], edges[] }.
 * The inside of nodes/edges is the FE's business and is not checked.
 */
public final class StoryScripts {

    public static final int MAX_NODES = 300;
    public static final int MAX_BYTES = 500 * 1024;
    private static final Set<String> VALID_STATUSES = Set.of("draft", "published");

    private StoryScripts() {
    }

    /**
     * Validates a story script from a request and returns the JSON stored in the DB column (null when raw is null).
     *
     * @throws InvalidRequestException (400) when the object breaks the storyScript contract.
     */
    public static String serialize(Object raw, ObjectMapper objectMapper) {
        if (raw == null) {
            return null;
        }
        Map<String, Object> map;
        String json;
        try {
            Object value = raw instanceof String s ? objectMapper.readValue(s, Object.class) : raw;
            if (!(value instanceof Map<?, ?>)) {
                throw new InvalidRequestException("storyScript phải là một object");
            }
            json = objectMapper.writeValueAsString(value);
            map = objectMapper.readValue(json, new TypeReference<Map<String, Object>>() {});
        } catch (JsonProcessingException ex) {
            throw new InvalidRequestException("storyScript không phải JSON hợp lệ");
        }

        if (json.getBytes(StandardCharsets.UTF_8).length > MAX_BYTES) {
            throw new InvalidRequestException("storyScript vượt quá dung lượng tối đa 500 KB");
        }
        Object version = map.get("version");
        if (!(version instanceof Number n) || n.doubleValue() != 1d) {
            throw new InvalidRequestException("storyScript.version phải là 1");
        }
        if (!(map.get("title") instanceof String)) {
            throw new InvalidRequestException("storyScript.title phải là chuỗi");
        }
        Object status = map.get("status");
        if (!(status instanceof String st) || !VALID_STATUSES.contains(st)) {
            throw new InvalidRequestException("storyScript.status phải là 'draft' hoặc 'published'");
        }
        Object narratorId = map.get("narratorId");
        if (narratorId != null && !(narratorId instanceof String)) {
            throw new InvalidRequestException("storyScript.narratorId phải là chuỗi hoặc null");
        }
        if (!(map.get("nodes") instanceof List<?> nodes)) {
            throw new InvalidRequestException("storyScript.nodes phải là mảng");
        }
        if (!(map.get("edges") instanceof List<?>)) {
            throw new InvalidRequestException("storyScript.edges phải là mảng");
        }
        if (nodes.size() > MAX_NODES) {
            throw new InvalidRequestException("storyScript tối đa " + MAX_NODES + " node");
        }
        if ("published".equals(status)) {
            String problem = playabilityProblem(nodes, (List<?>) map.get("edges"));
            if (problem != null) {
                throw new InvalidRequestException("Kịch bản đang xuất bản còn lỗi: " + problem
                        + ". Sửa hết lỗi, hoặc gỡ xuất bản để lưu bản nháp.");
            }
        }
        return json;
    }

    /**
     * First reason a published story cannot be played through, or null. Mirrors the editor's errors for the
     * steps a learner can reach: every exit wired, every step able to reach an end, and no empty step.
     */
    static String playabilityProblem(List<?> nodes, List<?> edges) {
        Map<String, Map<?, ?>> byId = new LinkedHashMap<>();
        for (Object o : nodes) {
            if (o instanceof Map<?, ?> n && n.get("id") instanceof String id) {
                byId.put(id, n);
            }
        }
        // First edge per (source, handle) wins, like the editor.
        Map<String, String> next = new HashMap<>();
        for (Object o : edges) {
            if (o instanceof Map<?, ?> e && e.get("source") instanceof String from && e.get("target") instanceof String to) {
                String handle = e.get("sourceHandle") instanceof String h && !h.isBlank() ? h : "next";
                next.putIfAbsent(from + "\u0000" + handle, to);
            }
        }
        String startId = byId.entrySet().stream().filter(en -> "start".equals(kind(en.getValue())))
                .map(Map.Entry::getKey).findFirst().orElse(null);
        if (startId == null) {
            return "thiếu nút Bắt đầu";
        }

        // Exits a learner can take from each step; required ones must be wired.
        Map<String, List<String>> exits = new HashMap<>();
        Set<String> reachable = new LinkedHashSet<>(List.of(startId));
        ArrayDeque<String> queue = new ArrayDeque<>(List.of(startId));
        while (!queue.isEmpty()) {
            String id = queue.poll();
            Map<?, ?> node = byId.get(id);
            Map<?, ?> data = node.get("data") instanceof Map<?, ?> d ? d : Map.of();
            List<String> required = new ArrayList<>();
            List<String> optional = new ArrayList<>();
            switch (kind(node)) {
                case "start" -> required.add("next");
                case "line" -> {
                    if (!(data.get("text") instanceof String t) || t.isBlank()) {
                        return "có lời thoại đang trống";
                    }
                    required.add("next");
                }
                case "choice" -> {
                    List<?> options = data.get("options") instanceof List<?> l ? l : List.of();
                    if (options.size() < 2) {
                        return "có câu lựa chọn chưa đủ 2 phương án";
                    }
                    for (Object opt : options) {
                        if (!(opt instanceof Map<?, ?> m) || !(m.get("id") instanceof String oid)
                                || !(m.get("label") instanceof String label) || label.isBlank()) {
                            return "có phương án lựa chọn chưa có nội dung";
                        }
                        required.add(oid);
                    }
                }
                case "quiz" -> {
                    if (!(data.get("question") instanceof String q) || q.isBlank()) {
                        return "có câu hỏi đang trống";
                    }
                    List<?> answers = data.get("answers") instanceof List<?> l ? l : List.of();
                    long filled = answers.stream().filter(a -> a instanceof Map<?, ?> m
                            && m.get("label") instanceof String s && !s.isBlank()).count();
                    boolean correctKnown = data.get("correctId") instanceof String cid && answers.stream()
                            .anyMatch(a -> a instanceof Map<?, ?> m && cid.equals(m.get("id")));
                    if (filled < 2 || !correctKnown) {
                        return "có câu hỏi chưa đủ 2 đáp án hoặc chưa chọn đáp án đúng";
                    }
                    required.add("correct");
                    optional.add("wrong");
                }
                case "end" -> { }
                default -> required.add("next");
            }
            List<String> targets = new ArrayList<>();
            for (String handle : required) {
                String to = next.get(id + "\u0000" + handle);
                if (to == null || !byId.containsKey(to)) {
                    return "có bước chưa nối tới bước tiếp theo";
                }
                targets.add(to);
            }
            for (String handle : optional) {
                String to = next.get(id + "\u0000" + handle);
                if (to != null && byId.containsKey(to)) {
                    targets.add(to);
                }
            }
            exits.put(id, targets);
            for (String to : targets) {
                if (reachable.add(to)) {
                    queue.add(to);
                }
            }
        }

        // Steps from which an end can still be reached (walking the exits backwards).
        Map<String, List<String>> incoming = new HashMap<>();
        exits.forEach((from, tos) -> tos.forEach(to -> incoming.computeIfAbsent(to, k -> new ArrayList<>()).add(from)));
        Set<String> canFinish = new HashSet<>();
        for (String id : reachable) {
            if ("end".equals(kind(byId.get(id)))) {
                canFinish.add(id);
            }
        }
        // Every exit is wired by now, so a step that cannot reach an end is going round in a loop.
        ArrayDeque<String> back = new ArrayDeque<>(canFinish);
        while (!back.isEmpty()) {
            for (String from : incoming.getOrDefault(back.poll(), List.of())) {
                if (canFinish.add(from)) {
                    back.add(from);
                }
            }
        }
        if (!canFinish.containsAll(reachable)) {
            return "có bước bị kẹt trong vòng lặp, không có đường nào tới Kết thúc";
        }
        return null;
    }

    /** The node's kind: data.kind, else its React Flow type. */
    private static String kind(Map<?, ?> node) {
        if (node.get("data") instanceof Map<?, ?> d && d.get("kind") instanceof String k) {
            return k;
        }
        return node.get("type") instanceof String t ? t : "";
    }

    /** True when the stored script JSON is a published one. */
    public static boolean isPublished(String json, ObjectMapper objectMapper) {
        return "published".equals(read(json, objectMapper).get("status"));
    }

    /** Ids of the characters a stored script shows: the narrator and every node's speaker. */
    public static Set<String> characterIds(String json, ObjectMapper objectMapper) {
        Map<String, Object> map = read(json, objectMapper);
        Set<String> ids = new LinkedHashSet<>();
        if (map.get("narratorId") instanceof String narrator && !narrator.isBlank()) {
            ids.add(narrator);
        }
        if (map.get("nodes") instanceof List<?> nodes) {
            for (Object node : nodes) {
                if (node instanceof Map<?, ?> n && n.get("data") instanceof Map<?, ?> data
                        && data.get("speakerId") instanceof String speaker && !speaker.isBlank()) {
                    ids.add(speaker);
                }
            }
        }
        return ids;
    }

    /** The stored script moved back to draft (content kept); the input when it cannot be read. */
    public static String asDraft(String json, ObjectMapper objectMapper) {
        Map<String, Object> map = new java.util.LinkedHashMap<>(read(json, objectMapper));
        if (map.isEmpty()) {
            return json;
        }
        map.put("status", "draft");
        try {
            return objectMapper.writeValueAsString(map);
        } catch (JsonProcessingException ex) {
            return json;
        }
    }

    /** The stored script's title, or "" when it has none. */
    public static String title(String json, ObjectMapper objectMapper) {
        return read(json, objectMapper).get("title") instanceof String t ? t : "";
    }

    private static Map<String, Object> read(String json, ObjectMapper objectMapper) {
        if (json == null || json.isBlank()) {
            return Map.of();
        }
        try {
            return objectMapper.readValue(json, new TypeReference<Map<String, Object>>() {});
        } catch (JsonProcessingException ex) {
            return Map.of();
        }
    }

    /**
     * The stored script as returned to a caller: authors get drafts too, everyone else only a published script
     * (otherwise null).
     */
    public static Object visible(Object script, boolean canSeeDrafts) {
        if (script == null || canSeeDrafts) {
            return script;
        }
        return script instanceof Map<?, ?> m && "published".equals(m.get("status")) ? script : null;
    }
}
