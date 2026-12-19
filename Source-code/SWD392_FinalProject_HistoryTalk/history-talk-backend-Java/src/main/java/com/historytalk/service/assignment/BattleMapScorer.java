package com.historytalk.service.assignment;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.historytalk.exception.InvalidRequestException;

import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;

/**
 * Server-side Battle Map Memory Challenge scorer.
 * <p>
 * Faithful 1-to-1 Java port of the frontend {@code battle-map-scoring.ts} + {@code battle-path.ts}
 * F1-style geometric matching algorithm, ensuring zero client-side trust for assignment grading.
 * On a map split into phases, a symbol drawn in another step than the answer's gets half credit.
 */
public final class BattleMapScorer {

    /** Distance, in % of image width, at which a symbol stops counting as placed right. */
    public static final double SCORE_TOLERANCE = 8.0;
    /** Points a route is resampled to before two routes are compared point by point. */
    public static final int RESAMPLE_POINTS = 20;
    /** Pair score threshold considered "Đúng" (below it is "Gần đúng"). */
    public static final double CORRECT_SCORE = 0.8;
    /** Hard cap on attempt symbols to prevent oversized payloads. */
    public static final int MAX_ATTEMPT_SYMBOLS = 200;

    private static final Set<String> LINE_SYMBOLS = Set.of(
            "arrow", "flank", "march", "retreat", "defenseLine", "stakes"
    );

    private static final Set<String> UNDIRECTED_LINE_SYMBOLS = Set.of(
            "defenseLine", "stakes"
    );

    private static final Map<String, Integer> SYMBOL_GROUP_MAP;

    static {
        Map<String, Integer> groups = new HashMap<>();
        // Group 0: Hướng hành động
        for (String t : List.of("arrow", "flank", "march", "retreat")) {
            groups.put(t, 0);
        }
        // Group 1: Lực lượng
        for (String t : List.of("infantry", "cavalry", "archer", "artillery", "armor", "navy", "airforce")) {
            groups.put(t, 1);
        }
        // Group 2: Trận địa
        for (String t : List.of("headquarters", "fort", "camp", "defenseLine", "stakes", "ambush")) {
            groups.put(t, 2);
        }
        // Group 3: Diễn biến
        for (String t : List.of("clash", "victory", "destroyed", "step", "label")) {
            groups.put(t, 3);
        }
        SYMBOL_GROUP_MAP = Collections.unmodifiableMap(groups);
    }

    private BattleMapScorer() {
    }

    public record MapPoint(double x, double y) {
    }

    public record SymbolData(
            String id,
            String type,
            String factionId,
            double x,
            double y,
            double size,
            double rotation,
            List<MapPoint> points,
            String phaseId
    ) {
        public SymbolData(String id, String type, String factionId, double x, double y,
                          double size, double rotation, List<MapPoint> points) {
            this(id, type, factionId, x, y, size, rotation, points, null);
        }
    }

    public record SymbolMatch(String answerId, String attemptId, double score) {
    }

    public record BattleMapScoreResult(
            double percent,
            List<SymbolMatch> matches,
            List<String> missedIds,
            List<String> extraIds,
            int answerCount,
            int attemptCount
    ) {
    }

    private record Candidate(int ai, int ui, double score) {
    }

    /** Text ("label") and step numbers are context, not something to redraw. */
    public static boolean isScoredSymbol(String type) {
        return type != null
                && SYMBOL_GROUP_MAP.containsKey(type)
                && !"label".equals(type)
                && !"step".equals(type);
    }

    public static boolean isLineSymbol(String type) {
        return type != null && LINE_SYMBOLS.contains(type);
    }

    /**
     * Checks whether a stored {@code battle_map} JSON is gradable:
     * {@code mode == "custom"}, non-blank {@code imageUrl}, and at least one scored symbol.
     */
    public static boolean isGradableMap(String battleMapJson, ObjectMapper objectMapper) {
        if (battleMapJson == null || battleMapJson.isBlank()) {
            return false;
        }
        try {
            JsonNode root = objectMapper.readTree(battleMapJson);
            return isGradableNode(root);
        } catch (JsonProcessingException ex) {
            return false;
        }
    }

    public static boolean isGradableRaw(Object rawBattleMap, ObjectMapper objectMapper) {
        if (rawBattleMap == null) {
            return false;
        }
        try {
            JsonNode root = rawBattleMap instanceof String s
                    ? objectMapper.readTree(s)
                    : objectMapper.valueToTree(rawBattleMap);
            return isGradableNode(root);
        } catch (Exception ex) {
            return false;
        }
    }

    private static boolean isGradableNode(JsonNode root) {
        if (root == null || !root.isObject()) {
            return false;
        }
        if (!"custom".equals(root.path("mode").asText(null))) {
            return false;
        }
        String imageUrl = root.path("imageUrl").asText("");
        if (imageUrl.isBlank()) {
            return false;
        }
        JsonNode symbolsNode = root.path("symbols");
        if (!symbolsNode.isArray()) {
            return false;
        }
        for (JsonNode sym : symbolsNode) {
            if (isScoredSymbol(sym.path("type").asText(null))) {
                return true;
            }
        }
        return false;
    }

    /**
     * Scores a learner's redrawn battle map JSON against the official/teacher's battle map JSON.
     *
     * @param answerJson   stored {@code historical_context.battle_map} JSON
     * @param attemptRaw   learner's submitted battle map (Object or JSON String)
     * @param aspect       image {@code width / height} ratio (defaults to 1.0 if null/non-positive)
     * @param objectMapper Jackson mapper
     * @return deterministic score result (0.0 – 100.0%)
     */
    public static BattleMapScoreResult score(
            String answerJson,
            Object attemptRaw,
            Double aspect,
            ObjectMapper objectMapper) {
        if (answerJson == null || answerJson.isBlank()) {
            throw new InvalidRequestException("Bối cảnh này chưa có lược đồ trận đánh để chấm điểm");
        }
        if (attemptRaw == null) {
            throw new InvalidRequestException("Vui lòng gửi bản vẽ lược đồ trận đánh trước khi nộp bài");
        }

        JsonNode answerNode;
        JsonNode attemptNode;
        try {
            answerNode = objectMapper.readTree(answerJson);
        } catch (JsonProcessingException ex) {
            throw new InvalidRequestException("Dữ liệu lược đồ gốc không hợp lệ");
        }
        try {
            attemptNode = attemptRaw instanceof String s
                    ? objectMapper.readTree(s)
                    : objectMapper.valueToTree(attemptRaw);
        } catch (Exception ex) {
            throw new InvalidRequestException("Dữ liệu lược đồ nộp bài không phải JSON hợp lệ");
        }

        if (!isGradableNode(answerNode)) {
            throw new InvalidRequestException("Lược đồ này chưa chấm được");
        }
        if (attemptNode == null || !attemptNode.isObject() || !attemptNode.path("symbols").isArray()) {
            throw new InvalidRequestException("Dữ liệu lược đồ nộp bài không hợp lệ (thiếu danh sách symbols)");
        }
        if (attemptNode.path("symbols").size() > MAX_ATTEMPT_SYMBOLS) {
            throw new InvalidRequestException("Số lượng ký hiệu nộp bài vượt quá giới hạn cho phép (" + MAX_ATTEMPT_SYMBOLS + ")");
        }

        double ratio = (aspect != null && Double.isFinite(aspect) && aspect > 0.0)
                ? Math.max(0.1, Math.min(10.0, aspect))
                : 1.0;

        List<SymbolData> answers = parseScoredSymbols(answerNode.path("symbols"));
        List<SymbolData> attempts = parseScoredSymbols(attemptNode.path("symbols"));

        Set<String> phases = new HashSet<>();
        for (JsonNode phase : answerNode.path("phases")) {
            String id = phase.path("id").asText(null);
            if (id != null && !id.isBlank()) {
                phases.add(id);
            }
        }

        return scoreSymbols(answers, attempts, ratio, phases);
    }

    public static BattleMapScoreResult scoreSymbols(
            List<SymbolData> answers,
            List<SymbolData> attempts,
            double aspect) {
        return scoreSymbols(answers, attempts, aspect, Set.of());
    }

    /**
     * Same as {@link #scoreSymbols(List, List, double)} on a map split into phases: a symbol drawn in another step
     * of the battle than the answer's gets half credit, like another type or side.
     */
    public static BattleMapScoreResult scoreSymbols(
            List<SymbolData> answers,
            List<SymbolData> attempts,
            double aspect,
            Set<String> phases) {
        double ratio = (Double.isFinite(aspect) && aspect > 0.0) ? aspect : 1.0;
        Set<String> knownPhases = phases != null ? phases : Set.of();

        List<Candidate> candidates = new ArrayList<>();
        for (int ai = 0; ai < answers.size(); ai++) {
            SymbolData a = answers.get(ai);
            for (int ui = 0; ui < attempts.size(); ui++) {
                SymbolData u = attempts.get(ui);
                if (!comparable(a, u)) {
                    continue;
                }
                double geom = geometry(a, u, ratio);
                if (geom <= 0.0) {
                    continue;
                }
                double typeFactor = Objects.equals(a.type(), u.type()) ? 1.0 : 0.5;
                double factionFactor = Objects.equals(a.factionId(), u.factionId()) ? 1.0 : 0.5;
                double stepFactor = stepOf(a, knownPhases).equals(stepOf(u, knownPhases)) ? 1.0 : 0.5;
                candidates.add(new Candidate(ai, ui, geom * typeFactor * factionFactor * stepFactor));
            }
        }

        // Greedy: best pairs first; ties fall back to answer then attempt order for determinism.
        candidates.sort((x, y) -> {
            int cmp = Double.compare(y.score(), x.score());
            if (cmp != 0) return cmp;
            cmp = Integer.compare(x.ai(), y.ai());
            if (cmp != 0) return cmp;
            return Integer.compare(x.ui(), y.ui());
        });

        Set<Integer> usedAnswer = new HashSet<>();
        Set<Integer> usedAttempt = new HashSet<>();
        List<Candidate> pairs = new ArrayList<>();
        for (Candidate c : candidates) {
            if (usedAnswer.contains(c.ai()) || usedAttempt.contains(c.ui())) {
                continue;
            }
            usedAnswer.add(c.ai());
            usedAttempt.add(c.ui());
            pairs.add(c);
        }
        pairs.sort(Comparator.comparingInt(Candidate::ai));

        int total = answers.size() + attempts.size();
        double sum = 0.0;
        List<SymbolMatch> matches = new ArrayList<>(pairs.size());
        for (Candidate p : pairs) {
            sum += p.score();
            double roundedMatchScore = Math.round(p.score() * 10000.0) / 10000.0;
            matches.add(new SymbolMatch(answers.get(p.ai()).id(), attempts.get(p.ui()).id(), roundedMatchScore));
        }

        List<String> missedIds = new ArrayList<>();
        for (int i = 0; i < answers.size(); i++) {
            if (!usedAnswer.contains(i)) {
                missedIds.add(answers.get(i).id());
            }
        }
        List<String> extraIds = new ArrayList<>();
        for (int i = 0; i < attempts.size(); i++) {
            if (!usedAttempt.contains(i)) {
                extraIds.add(attempts.get(i).id());
            }
        }

        double percent = total > 0 ? Math.round((1000.0 * 2.0 * sum) / total) / 10.0 : 0.0;
        return new BattleMapScoreResult(percent, matches, missedIds, extraIds, answers.size(), attempts.size());
    }

    /** Resamples {@code points} into {@code n} points evenly spaced by arc length. */
    public static List<MapPoint> resamplePath(List<MapPoint> points, int n) {
        if (points == null || points.isEmpty() || n <= 0) {
            return List.of();
        }
        double total = 0.0;
        for (int i = 1; i < points.size(); i++) {
            total += distance(points.get(i - 1), points.get(i));
        }
        if (points.size() < 2 || total == 0.0) {
            MapPoint p0 = points.get(0);
            List<MapPoint> flat = new ArrayList<>(n);
            for (int i = 0; i < n; i++) {
                flat.add(new MapPoint(p0.x(), p0.y()));
            }
            return flat;
        }

        List<MapPoint> out = new ArrayList<>(n);
        int segment = 1;
        double before = 0.0;
        for (int i = 0; i < n; i++) {
            double at = (total * i) / (n - 1);
            while (segment < points.size() - 1
                    && before + distance(points.get(segment - 1), points.get(segment)) < at) {
                before += distance(points.get(segment - 1), points.get(segment));
                segment++;
            }
            MapPoint a = points.get(segment - 1);
            MapPoint b = points.get(segment);
            double length = distance(a, b);
            double t = length == 0.0 ? 0.0 : Math.min(1.0, Math.max(0.0, (at - before) / length));
            out.add(new MapPoint(a.x() + (b.x() - a.x()) * t, a.y() + (b.y() - a.y()) * t));
        }
        return out;
    }

    /**
     * Step a symbol belongs to: its phase id when the answer has that phase, otherwise "" (the starting
     * positions / always-shown layer). On a map without phases every symbol is in the same step.
     */
    private static String stepOf(SymbolData s, Set<String> phases) {
        return s.phaseId() != null && phases.contains(s.phaseId()) ? s.phaseId() : "";
    }

    private static boolean comparable(SymbolData a, SymbolData b) {
        if (isLineSymbol(a.type()) != isLineSymbol(b.type())) {
            return false;
        }
        return Objects.equals(a.type(), b.type())
                || Objects.equals(SYMBOL_GROUP_MAP.get(a.type()), SYMBOL_GROUP_MAP.get(b.type()));
    }

    private static double geometry(SymbolData answer, SymbolData attempt, double aspect) {
        if (!isLineSymbol(answer.type())) {
            double d = distance(
                    new MapPoint(answer.x(), answer.y() / aspect),
                    new MapPoint(attempt.x(), attempt.y() / aspect));
            return Math.max(0.0, 1.0 - d / SCORE_TOLERANCE);
        }
        List<MapPoint> a = route(answer, aspect);
        List<MapPoint> b = route(attempt, aspect);
        double gap = meanGap(a, b);
        if (UNDIRECTED_LINE_SYMBOLS.contains(answer.type())) {
            List<MapPoint> reversed = new ArrayList<>(b);
            Collections.reverse(reversed);
            gap = Math.min(gap, meanGap(a, reversed));
        }
        return Math.max(0.0, 1.0 - gap / SCORE_TOLERANCE);
    }

    private static List<MapPoint> route(SymbolData s, double aspect) {
        List<MapPoint> ctrl = controlPoints(s, aspect);
        List<MapPoint> scaled = new ArrayList<>(ctrl.size());
        for (MapPoint p : ctrl) {
            scaled.add(new MapPoint(p.x(), p.y() / aspect));
        }
        return resamplePath(scaled, RESAMPLE_POINTS);
    }

    private static List<MapPoint> controlPoints(SymbolData s, double aspect) {
        if (s.points() != null && s.points().size() >= 2) {
            return s.points();
        }
        double rad = Math.toRadians(s.rotation());
        double cos = Math.cos(rad);
        double sin = Math.sin(rad);
        double[][] local = "flank".equals(s.type())
                ? new double[][]{{-0.44, 0.19}, {-0.02, -0.12}, {0.44, 0.13}}
                : new double[][]{{-0.46, 0.0}, {0.46, 0.0}};
        List<MapPoint> pts = new ArrayList<>(local.length);
        for (double[] uv : local) {
            double u = uv[0];
            double v = uv[1];
            pts.add(new MapPoint(
                    s.x() + (u * cos - v * sin) * s.size(),
                    s.y() + (u * sin + v * cos) * s.size() * aspect));
        }
        return pts;
    }

    private static double meanGap(List<MapPoint> a, List<MapPoint> b) {
        if (a.isEmpty() || b.isEmpty()) {
            return Double.POSITIVE_INFINITY;
        }
        int len = Math.min(a.size(), b.size());
        double sum = 0.0;
        for (int i = 0; i < len; i++) {
            sum += distance(a.get(i), b.get(i));
        }
        return sum / len;
    }

    private static double distance(MapPoint a, MapPoint b) {
        return Math.hypot(a.x() - b.x(), a.y() - b.y());
    }

    private static List<SymbolData> parseScoredSymbols(JsonNode symbolsNode) {
        if (symbolsNode == null || !symbolsNode.isArray()) {
            return List.of();
        }
        List<SymbolData> out = new ArrayList<>();
        int idx = 0;
        for (JsonNode sym : symbolsNode) {
            idx++;
            if (!sym.isObject()) {
                continue;
            }
            String type = sym.path("type").asText(null);
            if (!isScoredSymbol(type)) {
                continue;
            }
            String id = sym.path("id").asText("sym-" + idx);
            String factionId = sym.path("factionId").asText("");
            String phaseId = sym.hasNonNull("phaseId") ? sym.path("phaseId").asText(null) : null;
            double x = sym.path("x").asDouble(Double.NaN);
            double y = sym.path("y").asDouble(Double.NaN);
            double size = sym.path("size").asDouble(7.0);
            double rotation = sym.path("rotation").asDouble(0.0);

            List<MapPoint> pts = null;
            JsonNode pointsNode = sym.path("points");
            if (pointsNode.isArray() && pointsNode.size() >= 2) {
                List<MapPoint> parsedPts = new ArrayList<>(pointsNode.size());
                boolean valid = true;
                for (JsonNode p : pointsNode) {
                    double px = p.path("x").asDouble(Double.NaN);
                    double py = p.path("y").asDouble(Double.NaN);
                    if (!Double.isFinite(px) || !Double.isFinite(py)) {
                        valid = false;
                        break;
                    }
                    parsedPts.add(new MapPoint(px, py));
                }
                if (valid) {
                    pts = parsedPts;
                }
            }

            if (pts == null && (!Double.isFinite(x) || !Double.isFinite(y))) {
                continue;
            }
            out.add(new SymbolData(
                    id,
                    type,
                    factionId,
                    Double.isFinite(x) ? x : 0.0,
                    Double.isFinite(y) ? y : 0.0,
                    Double.isFinite(size) ? size : 7.0,
                    Double.isFinite(rotation) ? rotation : 0.0,
                    pts,
                    phaseId));
        }
        return out;
    }
}
