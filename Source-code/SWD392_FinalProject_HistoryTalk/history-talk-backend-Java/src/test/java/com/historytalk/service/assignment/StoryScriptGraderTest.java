package com.historytalk.service.assignment;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.historytalk.exception.InvalidRequestException;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;

class StoryScriptGraderTest {

    private final ObjectMapper objectMapper = new ObjectMapper();

    private String publishedStoryWithQuiz() throws Exception {
        Map<String, Object> script = Map.of(
                "version", 1,
                "title", "Chiến thắng Bạch Đằng",
                "narratorId", "char-1",
                "status", "published",
                "nodes", List.of(
                        Map.of("id", "n-start", "type", "start", "data", Map.of("kind", "start")),
                        Map.of("id", "n-1", "type", "line", "data", Map.of("kind", "line", "text", "Mở đầu")),
                        Map.of("id", "n-q1", "type", "quiz", "data", Map.of("kind", "quiz", "correctId", "opt-a")),
                        Map.of("id", "n-q2", "type", "quiz", "data", Map.of("kind", "quiz", "correctId", "opt-b")),
                        Map.of("id", "n-end", "type", "end", "data", Map.of("kind", "end", "title", "Kết thúc"))
                ),
                "edges", List.of(
                        Map.of("id", "e1", "source", "n-start", "sourceHandle", "next", "target", "n-1"),
                        Map.of("id", "e2", "source", "n-1", "sourceHandle", "next", "target", "n-q1"),
                        Map.of("id", "e3", "source", "n-q1", "sourceHandle", "correct", "target", "n-q2"),
                        Map.of("id", "e4", "source", "n-q1", "sourceHandle", "wrong", "target", "n-q2"),
                        Map.of("id", "e5", "source", "n-q2", "sourceHandle", "correct", "target", "n-end")
                )
        );
        return objectMapper.writeValueAsString(script);
    }

    @Test
    @DisplayName("isPlayablePublished yêu cầu status=published và > 1 node")
    void testIsPlayablePublished() throws Exception {
        assertTrue(StoryScriptGrader.isPlayablePublished(publishedStoryWithQuiz(), objectMapper));

        String draft = objectMapper.writeValueAsString(Map.of(
                "version", 1, "title", "Draft", "status", "draft",
                "nodes", List.of(Map.of("id", "s"), Map.of("id", "e")), "edges", List.of()));
        assertFalse(StoryScriptGrader.isPlayablePublished(draft, objectMapper));

        String oneNode = objectMapper.writeValueAsString(Map.of(
                "version", 1, "title", "Empty", "status", "published",
                "nodes", List.of(Map.of("id", "s")), "edges", List.of()));
        assertFalse(StoryScriptGrader.isPlayablePublished(oneNode, objectMapper));
    }

    @Test
    @DisplayName("Hành trình hợp lệ đến node end và chấm lại quiz chính xác trên server")
    void testVerifyAndGrade_ValidPathWithQuizzes() throws Exception {
        StoryScriptGrader.StoryGradeResult result = StoryScriptGrader.verifyAndGrade(
                publishedStoryWithQuiz(),
                List.of("n-1", "n-q1", "n-q2", "n-end"),
                Map.of("n-q1", "opt-a", "n-q2", "opt-wrong"),
                objectMapper);

        assertEquals(4, result.completedNodesCount());
        assertEquals(1, result.quizCorrectCount());
        assertEquals(2, result.quizTotalCount());
        assertEquals("n-end", result.endNodeId());
    }

    @Test
    @DisplayName("Chấp nhận hành trình có cả node start ở đầu và loại bỏ node trùng liên tiếp")
    void testVerifyAndGrade_IncludesStartAndConsecutiveDuplicate() throws Exception {
        StoryScriptGrader.StoryGradeResult result = StoryScriptGrader.verifyAndGrade(
                publishedStoryWithQuiz(),
                List.of("n-start", "n-1", "n-1", "n-q1", "n-q2", "n-end"),
                Map.of("n-q1", "opt-a", "n-q2", "opt-b"),
                objectMapper);

        assertEquals(4, result.completedNodesCount());
        assertEquals(2, result.quizCorrectCount());
        assertEquals(2, result.quizTotalCount());
    }

    @Test
    @DisplayName("Từ chối khi học sinh chưa đọc tới node end")
    void testVerifyAndGrade_NotReachedEnd_Throws() throws Exception {
        assertThrows(InvalidRequestException.class, () -> StoryScriptGrader.verifyAndGrade(
                publishedStoryWithQuiz(),
                List.of("n-1", "n-q1"),
                Map.of("n-q1", "opt-a"),
                objectMapper));
    }

    @Test
    @DisplayName("Từ chối khi học sinh nhảy cóc node không có cạnh nối (anti-cheat)")
    void testVerifyAndGrade_TeleportPath_Throws() throws Exception {
        assertThrows(InvalidRequestException.class, () -> StoryScriptGrader.verifyAndGrade(
                publishedStoryWithQuiz(),
                List.of("n-1", "n-end"),
                Map.of(),
                objectMapper));
    }

    @Test
    @DisplayName("Từ chối khi hành trình không bắt đầu từ điểm khởi đầu")
    void testVerifyAndGrade_InvalidEntry_Throws() throws Exception {
        assertThrows(InvalidRequestException.class, () -> StoryScriptGrader.verifyAndGrade(
                publishedStoryWithQuiz(),
                List.of("n-q2", "n-end"),
                Map.of(),
                objectMapper));
    }
}
