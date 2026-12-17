package com.historytalk.service.assignment;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.historytalk.exception.InvalidRequestException;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;

class BattleMapScorerTest {

    private final ObjectMapper objectMapper = new ObjectMapper();

    private String mapJson(List<Map<String, Object>> symbols, String mode, String imageUrl) throws Exception {
        Map<String, Object> root = Map.of(
                "version", 1,
                "mode", mode,
                "imageUrl", imageUrl,
                "imageSource", "",
                "factions", List.of(
                        Map.of("id", "a", "name", "Ta", "color", "#c0392b"),
                        Map.of("id", "b", "name", "Địch", "color", "#2980b9")
                ),
                "symbols", symbols
        );
        return objectMapper.writeValueAsString(root);
    }

    private String customMap(List<Map<String, Object>> symbols) throws Exception {
        return mapJson(symbols, "custom", "https://example.com/map.png");
    }

    private Map<String, Object> pt(String id, String type, double x, double y, String factionId) {
        return Map.of(
                "id", id,
                "type", type,
                "factionId", factionId,
                "label", "",
                "x", x,
                "y", y,
                "size", 7,
                "rotation", 0
        );
    }

    private Map<String, Object> route(String id, String type, String factionId, List<Map<String, Object>> points) {
        return Map.of(
                "id", id,
                "type", type,
                "factionId", factionId,
                "label", "",
                "x", 50,
                "y", 50,
                "size", 20,
                "rotation", 0,
                "points", points
        );
    }

    @Test
    @DisplayName("isGradableMap kiểm tra mode=custom, imageUrl và có ít nhất 1 symbol chấm điểm")
    void testIsGradableMap() throws Exception {
        assertTrue(BattleMapScorer.isGradableMap(customMap(List.of(pt("a1", "infantry", 50, 50, "a"))), objectMapper));
        assertFalse(BattleMapScorer.isGradableMap(customMap(List.of(pt("l1", "label", 50, 50, "a"))), objectMapper));
        assertFalse(BattleMapScorer.isGradableMap(customMap(List.of(pt("s1", "step", 50, 50, "a"))), objectMapper));
        assertFalse(BattleMapScorer.isGradableMap(mapJson(List.of(pt("a1", "infantry", 50, 50, "a")), "image", "https://example.com/map.png"), objectMapper));
        assertFalse(BattleMapScorer.isGradableMap(mapJson(List.of(pt("a1", "infantry", 50, 50, "a")), "custom", ""), objectMapper));
    }

    @Test
    @DisplayName("Bản vẽ trùng khớp 100% đạt 100.0%")
    void testScore_ExactMatch() throws Exception {
        String answer = customMap(List.of(
                pt("a1", "infantry", 50, 50, "a"),
                route("a2", "arrow", "a", List.of(Map.of("x", 20, "y", 20), Map.of("x", 60, "y", 40)))
        ));
        BattleMapScorer.BattleMapScoreResult score = BattleMapScorer.score(answer, answer, 1.0, objectMapper);
        assertEquals(100.0, score.percent());
        assertEquals(2, score.matches().size());
        assertTrue(score.missedIds().isEmpty());
        assertTrue(score.extraIds().isEmpty());
    }

    @Test
    @DisplayName("Bỏ qua label/step khi chấm điểm")
    void testScore_IgnoresLabelAndStep() throws Exception {
        String answer = customMap(List.of(pt("a1", "infantry", 50, 50, "a"), pt("l1", "label", 10, 10, "a")));
        String attempt = customMap(List.of(pt("t", "label", 50, 50, "a")));
        BattleMapScorer.BattleMapScoreResult score = BattleMapScorer.score(answer, attempt, 1.0, objectMapper);
        assertEquals(0.0, score.percent());
        assertEquals(1, score.answerCount());
        assertEquals(0, score.attemptCount());
        assertEquals(List.of("a1"), score.missedIds());
    }

    @Test
    @DisplayName("Điểm lệch 4% (nửa tolerance 8%) đạt 50%, lệch 9% đạt 0%")
    void testScore_PointDistanceFalloff() throws Exception {
        String answer = customMap(List.of(pt("a1", "infantry", 50, 50, "a")));
        String halfOff = customMap(List.of(pt("u1", "infantry", 54, 50, "a")));
        String tooFar = customMap(List.of(pt("u1", "infantry", 59, 50, "a")));

        assertEquals(50.0, BattleMapScorer.score(answer, halfOff, 1.0, objectMapper).percent());
        assertEquals(0.0, BattleMapScorer.score(answer, tooFar, 1.0, objectMapper).percent());
    }

    @Test
    @DisplayName("Cùng nhóm lực lượng (infantry vs cavalry) giảm 50%, khác phe giảm 50%, khác nhóm 0%")
    void testScore_TypeAndFactionPenalties() throws Exception {
        String answer = customMap(List.of(pt("a", "infantry", 50, 50, "a")));
        assertEquals(50.0, BattleMapScorer.score(answer, customMap(List.of(pt("u", "cavalry", 50, 50, "a"))), 1.0, objectMapper).percent());
        assertEquals(50.0, BattleMapScorer.score(answer, customMap(List.of(pt("u", "infantry", 50, 50, "b"))), 1.0, objectMapper).percent());
        assertEquals(0.0, BattleMapScorer.score(answer, customMap(List.of(pt("u", "fort", 50, 50, "a"))), 1.0, objectMapper).percent());
    }

    @Test
    @DisplayName("Mũi tên ngược chiều đạt 0%, phòng tuyến / bãi cọc ngược chiều vẫn đạt 100%")
    void testScore_DirectedVsUndirectedLines() throws Exception {
        List<Map<String, Object>> fwd = List.of(Map.of("x", 10, "y", 50), Map.of("x", 50, "y", 50));
        List<Map<String, Object>> rev = List.of(Map.of("x", 50, "y", 50), Map.of("x", 10, "y", 50));

        assertEquals(0.0, BattleMapScorer.score(
                customMap(List.of(route("a", "arrow", "a", fwd))),
                customMap(List.of(route("u", "arrow", "a", rev))),
                1.0, objectMapper).percent());

        assertEquals(100.0, BattleMapScorer.score(
                customMap(List.of(route("a", "defenseLine", "a", fwd))),
                customMap(List.of(route("u", "defenseLine", "a", rev))),
                1.0, objectMapper).percent());

        assertEquals(100.0, BattleMapScorer.score(
                customMap(List.of(route("a", "stakes", "a", fwd))),
                customMap(List.of(route("u", "stakes", "a", rev))),
                1.0, objectMapper).percent());
    }

    @Test
    @DisplayName("Chuẩn hóa khoảng cách dọc theo aspect ratio (aspect=2, dy=8% => d=4% => 50%)")
    void testScore_AspectRatioScaling() throws Exception {
        String answer = customMap(List.of(pt("a", "infantry", 50, 50, "a")));
        String attempt = customMap(List.of(pt("u", "infantry", 50, 58, "a")));
        assertEquals(50.0, BattleMapScorer.score(answer, attempt, 2.0, objectMapper).percent());
    }

    private String phasedMap(List<Map<String, Object>> symbols) throws Exception {
        Map<String, Object> root = new java.util.HashMap<>(objectMapper.readValue(customMap(symbols), Map.class));
        root.put("phases", List.of(
                Map.of("id", "p1", "title", "1", "narration", "", "camera", "auto"),
                Map.of("id", "p2", "title", "2", "narration", "", "camera", "auto")));
        return objectMapper.writeValueAsString(root);
    }

    private Map<String, Object> inPhase(Map<String, Object> symbol, String phaseId) {
        Map<String, Object> copy = new java.util.HashMap<>(symbol);
        copy.put("phaseId", phaseId);
        return copy;
    }

    @Test
    @DisplayName("Lược đồ chia giai đoạn: vẽ đúng bước đạt 100%, sai bước hoặc vào bố trí ban đầu chỉ đạt 50%")
    void testScore_Phases_OtherStepHalfCredit() throws Exception {
        String answer = phasedMap(List.of(inPhase(pt("a", "infantry", 50, 50, "a"), "p1")));
        assertEquals(100.0, BattleMapScorer.score(answer, phasedMap(List.of(inPhase(pt("u", "infantry", 50, 50, "a"), "p1"))), 1.0, objectMapper).percent());
        assertEquals(50.0, BattleMapScorer.score(answer, phasedMap(List.of(inPhase(pt("u", "infantry", 50, 50, "a"), "p2"))), 1.0, objectMapper).percent());
        assertEquals(50.0, BattleMapScorer.score(answer, phasedMap(List.of(pt("u", "infantry", 50, 50, "a"))), 1.0, objectMapper).percent());
    }

    @Test
    @DisplayName("Lược đồ chia giai đoạn: phaseId không còn tồn tại tính là bố trí ban đầu")
    void testScore_Phases_UnknownPhaseIsStartingLayer() throws Exception {
        String answer = phasedMap(List.of(inPhase(pt("a", "fort", 50, 50, "a"), "gone")));
        assertEquals(100.0, BattleMapScorer.score(answer, phasedMap(List.of(pt("u", "fort", 50, 50, "a"))), 1.0, objectMapper).percent());
    }

    @Test
    @DisplayName("Lược đồ không chấm được ném InvalidRequestException")
    void testScore_NotGradable_Throws() throws Exception {
        String imageOnly = mapJson(List.of(), "image", "https://example.com/map.png");
        assertThrows(InvalidRequestException.class,
                () -> BattleMapScorer.score(imageOnly, customMap(List.of()), 1.0, objectMapper));
    }
}
