package com.historytalk.service.historicalContext;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.historytalk.exception.InvalidRequestException;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/** A published story must be playable to the end; a draft may be saved in any state. */
class StoryScriptsPlayabilityTest {

    private final ObjectMapper json = new ObjectMapper();

    private static Map<String, Object> node(String id, String kind, Map<String, Object> data) {
        Map<String, Object> d = new HashMap<>(data);
        d.put("kind", kind);
        return Map.of("id", id, "type", kind, "data", d);
    }

    private static Map<String, Object> edge(String from, String handle, String to) {
        return Map.of("source", from, "sourceHandle", handle, "target", to);
    }

    /** start → choice (a → l1, b → l2) → l1/l2 → end. */
    private static Map<String, Object> story(String status, List<Map<String, Object>> edges) {
        Map<String, Object> s = new HashMap<>();
        s.put("version", 1);
        s.put("title", "Ngô Quyền và trận Bạch Đằng");
        s.put("status", status);
        s.put("nodes", List.of(
                node("start", "start", Map.of()),
                node("c", "choice", Map.of("prompt", "Khi nào tấn công?", "options", List.of(
                        Map.of("id", "a", "label", "Khi triều lên"), Map.of("id", "b", "label", "Khi triều rút")))),
                node("l1", "line", Map.of("text", "Lúc ấy cọc còn chìm.")),
                node("l2", "line", Map.of("text", "Đúng, triều rút thì cọc nhô lên.")),
                node("end", "end", Map.of("title", "Khởi nguồn độc lập"))));
        s.put("edges", edges);
        return s;
    }

    private static List<Map<String, Object>> goodEdges() {
        return new ArrayList<>(List.of(edge("start", "next", "c"), edge("c", "a", "l1"), edge("c", "b", "l2"),
                edge("l1", "next", "end"), edge("l2", "next", "end")));
    }

    @Test
    void publishedPlayableStoryIsSaved() {
        assertThatCode(() -> StoryScripts.serialize(story("published", goodEdges()), json)).doesNotThrowAnyException();
    }

    @Test
    void publishedStoryWithALoopIsRefused() {
        List<Map<String, Object>> edges = goodEdges();
        edges.removeIf(e -> e.get("source").equals("l1"));
        edges.add(edge("l1", "next", "c")); // back to the question: one branch never ends
        edges.removeIf(e -> e.get("source").equals("l2"));
        edges.add(edge("l2", "next", "c"));
        assertThatThrownBy(() -> StoryScripts.serialize(story("published", edges), json))
                .isInstanceOf(InvalidRequestException.class)
                .hasMessageContaining("vòng lặp")
                .hasMessageContaining("gỡ xuất bản");
    }

    @Test
    void publishedStoryWithAnUnwiredOptionIsRefused() {
        List<Map<String, Object>> edges = goodEdges();
        edges.removeIf(e -> "b".equals(e.get("sourceHandle")));
        assertThatThrownBy(() -> StoryScripts.serialize(story("published", edges), json))
                .isInstanceOf(InvalidRequestException.class)
                .hasMessageContaining("chưa nối");
    }

    @Test
    void draftIsSavedEvenWhenBroken() {
        List<Map<String, Object>> edges = goodEdges();
        edges.removeIf(e -> e.get("source").equals("l1"));
        edges.add(edge("l1", "next", "c"));
        edges.removeIf(e -> e.get("source").equals("l2"));
        edges.add(edge("l2", "next", "c"));
        assertThatCode(() -> StoryScripts.serialize(story("draft", edges), json)).doesNotThrowAnyException();
    }

    @Test
    void stepsNobodyCanReachDoNotBlockPublishing() {
        Map<String, Object> s = story("published", goodEdges());
        List<Object> nodes = new ArrayList<>((List<?>) s.get("nodes"));
        nodes.add(node("orphan", "line", Map.of("text", "")));
        s.put("nodes", nodes);
        assertThat(StoryScripts.playabilityProblem(nodes, (List<?>) s.get("edges"))).isNull();
    }
}
