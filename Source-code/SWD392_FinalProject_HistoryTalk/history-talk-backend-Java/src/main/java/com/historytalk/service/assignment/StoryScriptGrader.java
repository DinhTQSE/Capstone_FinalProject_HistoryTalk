package com.historytalk.service.assignment;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.historytalk.exception.InvalidRequestException;
import com.historytalk.service.historicalContext.StoryScripts;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * Server-side verifier and grader for Visual Novel assignments ({@code VISUAL_NOVEL_READING}).
 * <p>
 * Verifies the learner's traversal path against the stored {@code historical_context.story_script}
 * graph ({@code nodes[]} and {@code edges[]}), ensures an ending node was legitimately reached,
 * and re-grades all checkpoint {@code quiz} nodes along the traversed branch on the server.
 */
public final class StoryScriptGrader {

    private static final int MAX_VISITED_PATH_LENGTH = StoryScripts.MAX_NODES * 3;

    private StoryScriptGrader() {
    }

    public record StoryGradeResult(
            int completedNodesCount,
            int quizCorrectCount,
            int quizTotalCount,
            String endNodeId
    ) {
    }

    private record NodeInfo(String id, String kind, String correctAnswerId) {
    }

    /**
     * Checks whether a stored {@code story_script} JSON is published and playable
     * ({@code status == "published"} and {@code nodes.size() > 1}).
     */
    public static boolean isPlayablePublished(String storyScriptJson, ObjectMapper objectMapper) {
        if (storyScriptJson == null || storyScriptJson.isBlank()) {
            return false;
        }
        try {
            JsonNode root = objectMapper.readTree(storyScriptJson);
            if (!root.isObject() || !"published".equals(root.path("status").asText(null))) {
                return false;
            }
            JsonNode nodes = root.path("nodes");
            return nodes.isArray() && nodes.size() > 1;
        } catch (JsonProcessingException ex) {
            return false;
        }
    }

    /**
     * Verifies the student's visited node path against the published story graph and re-grades
     * any {@code quiz} checkpoint nodes encountered along the path.
     */
    public static StoryGradeResult verifyAndGrade(
            String storyScriptJson,
            List<String> visitedNodeIds,
            Map<String, String> storyQuizAnswers,
            ObjectMapper objectMapper) {
        if (!isPlayablePublished(storyScriptJson, objectMapper)) {
            throw new InvalidRequestException("Bối cảnh này chưa có kịch bản Visual Novel đã xuất bản để chấm điểm");
        }
        if (visitedNodeIds == null || visitedNodeIds.isEmpty()) {
            throw new InvalidRequestException("Bạn cần đọc đến hết kịch bản Visual Novel trước khi nộp bài");
        }
        if (visitedNodeIds.size() > MAX_VISITED_PATH_LENGTH) {
            throw new InvalidRequestException("Hành trình đọc kịch bản không hợp lệ (vượt quá giới hạn số bước)");
        }

        JsonNode root;
        try {
            root = objectMapper.readTree(storyScriptJson);
        } catch (JsonProcessingException ex) {
            throw new InvalidRequestException("Dữ liệu kịch bản Visual Novel không hợp lệ");
        }

        Map<String, NodeInfo> nodesById = new HashMap<>();
        String startNodeId = null;
        Set<String> endNodeIds = new HashSet<>();

        for (JsonNode node : root.path("nodes")) {
            if (!node.isObject()) {
                continue;
            }
            String id = node.path("id").asText(null);
            if (id == null || id.isBlank()) {
                continue;
            }
            JsonNode data = node.path("data");
            String kind = data.path("kind").asText(node.path("type").asText(""));
            String correctId = "quiz".equals(kind) ? data.path("correctId").asText(null) : null;
            nodesById.put(id, new NodeInfo(id, kind, correctId));
            if ("start".equals(kind) && startNodeId == null) {
                startNodeId = id;
            } else if ("end".equals(kind)) {
                endNodeIds.add(id);
            }
        }

        // Build adjacency map: source -> set of valid targets
        Map<String, Set<String>> adjacency = new HashMap<>();
        String firstPlayableNodeId = null;
        for (JsonNode edge : root.path("edges")) {
            if (!edge.isObject()) {
                continue;
            }
            String source = edge.path("source").asText(null);
            String target = edge.path("target").asText(null);
            if (source == null || target == null) {
                continue;
            }
            adjacency.computeIfAbsent(source, k -> new HashSet<>()).add(target);
            if (startNodeId != null && startNodeId.equals(source) && firstPlayableNodeId == null) {
                String handle = edge.path("sourceHandle").asText("");
                if (handle.isBlank() || "next".equals(handle)) {
                    firstPlayableNodeId = target;
                }
            }
        }

        // Fallback if the start node had an outgoing edge with a non-default handle
        if (startNodeId != null && firstPlayableNodeId == null) {
            Set<String> startTargets = adjacency.getOrDefault(startNodeId, Set.of());
            if (!startTargets.isEmpty()) {
                firstPlayableNodeId = startTargets.iterator().next();
            }
        }

        // Normalize consecutive duplicate ids (e.g. React re-render) while rejecting blank/unknown ids
        List<String> path = new ArrayList<>();
        for (String rawId : visitedNodeIds) {
            if (rawId == null || rawId.isBlank() || !nodesById.containsKey(rawId)) {
                throw new InvalidRequestException("Hành trình đọc kịch bản chứa bước không tồn tại trong kịch bản");
            }
            if (path.isEmpty() || !path.get(path.size() - 1).equals(rawId)) {
                path.add(rawId);
            }
        }

        // Validate entry node: must start at startNodeId or firstPlayableNodeId (when start node exists)
        if (startNodeId != null) {
            String entry = path.get(0);
            boolean validEntry = entry.equals(startNodeId)
                    || (firstPlayableNodeId != null && entry.equals(firstPlayableNodeId));
            if (!validEntry) {
                throw new InvalidRequestException("Hành trình đọc kịch bản phải bắt đầu từ điểm khởi đầu của truyện");
            }
        }

        // Validate every transition along edges[]
        for (int i = 0; i < path.size() - 1; i++) {
            String from = path.get(i);
            String to = path.get(i + 1);
            Set<String> allowedTargets = adjacency.getOrDefault(from, Set.of());
            if (!allowedTargets.contains(to)) {
                throw new InvalidRequestException("Hành trình đọc kịch bản không hợp lệ (bước chuyển không có trong kịch bản)");
            }
        }

        // Validate completion: must reach an end node (if script defines any end node),
        // or a terminal node if the script has no explicit end node.
        String lastNodeId = path.get(path.size() - 1);
        if (!endNodeIds.isEmpty()) {
            if (!endNodeIds.contains(lastNodeId)) {
                throw new InvalidRequestException("Bạn cần đọc đến hết kịch bản Visual Novel trước khi nộp bài");
            }
        } else {
            Set<String> outgoingFromLast = adjacency.getOrDefault(lastNodeId, Set.of());
            if (!outgoingFromLast.isEmpty()) {
                throw new InvalidRequestException("Bạn cần đọc đến hết kịch bản Visual Novel trước khi nộp bài");
            }
        }

        // Count unique playable nodes visited (excluding synthetic "start" node) and grade visited quiz nodes
        Set<String> uniqueVisitedPlayable = new LinkedHashSet<>();
        Set<String> visitedQuizNodeIds = new LinkedHashSet<>();
        for (String nodeId : path) {
            NodeInfo info = nodesById.get(nodeId);
            if (!"start".equals(info.kind())) {
                uniqueVisitedPlayable.add(nodeId);
            }
            if ("quiz".equals(info.kind())) {
                visitedQuizNodeIds.add(nodeId);
            }
        }

        int quizTotal = visitedQuizNodeIds.size();
        int quizCorrect = 0;
        for (String quizNodeId : visitedQuizNodeIds) {
            NodeInfo info = nodesById.get(quizNodeId);
            String selected = storyQuizAnswers != null ? storyQuizAnswers.get(quizNodeId) : null;
            if (info.correctAnswerId() != null && info.correctAnswerId().equals(selected)) {
                quizCorrect++;
            }
        }

        return new StoryGradeResult(
                uniqueVisitedPlayable.size(),
                quizCorrect,
                quizTotal,
                lastNodeId
        );
    }
}
