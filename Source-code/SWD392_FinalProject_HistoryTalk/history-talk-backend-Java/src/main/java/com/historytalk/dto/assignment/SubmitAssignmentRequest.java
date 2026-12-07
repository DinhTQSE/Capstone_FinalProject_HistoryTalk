package com.historytalk.dto.assignment;

import io.swagger.v3.oas.annotations.media.Schema;
import lombok.*;

import java.util.List;
import java.util.Map;
import java.util.UUID;

@Getter
@Setter
@NoArgsConstructor
@AllArgsConstructor
@Builder
public class SubmitAssignmentRequest {

    @Schema(description = "ID phiên làm bài Quiz (nếu nộp bài QUIZ_TEST)", example = "c83b23e1-7e89-4912-a1b2-998877665544")
    private UUID quizSessionId;

    @Schema(description = "ID phiên chat AI Bước 1 với nhân vật (nếu nộp bài AI_CHAT_ROLEPLAY)", example = "d94c34e2-8f90-4823-b2c3-112233445566")
    private UUID chatSessionId;

    @Schema(description = "ID phiên vấn đáp AI Bước 2 (mode=EXAM, liên kết với phiên chat Bước 1 qua sourceSessionId)", example = "e15d45f3-9a01-4934-c3d4-223344556677")
    private UUID examSessionId;

    @Schema(description = "Số giây đọc tích lũy cuối cùng kể từ nhịp heartbeat trước khi bấm nộp bài (CONTEXT_READING / VISUAL_NOVEL_READING)", example = "4")
    private Integer finalActiveDeltaSeconds;

    @Schema(description = "Bản đồ lược đồ trận đánh học sinh vẽ lại để Server chấm điểm (BATTLE_MAP_MEMORY)")
    private Object battleMapAttempt;

    @Schema(description = "Tỷ lệ khung hình width/height của ảnh nền bản đồ trận đánh (mặc định 1.0)", example = "1.5")
    private Double battleMapAspect;

    @Schema(description = "Chuỗi nodeId theo thứ tự học sinh đã đi qua trong kịch bản Visual Novel (VISUAL_NOVEL_READING)")
    private List<String> visitedNodeIds;

    @Schema(description = "Các đáp án học sinh đã chọn tại node quiz trong Visual Novel (map nodeId -> selectedAnswerId)")
    private Map<String, String> storyQuizAnswers;
}
