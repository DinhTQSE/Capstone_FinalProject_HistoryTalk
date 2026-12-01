package com.historytalk.controller.chat;

import com.historytalk.dto.ApiResponse;
import com.historytalk.dto.PaginatedApiResponse;
import com.historytalk.dto.PaginatedResponse;
import com.historytalk.dto.chat.ChatHistoryGroupResponse;
import com.historytalk.dto.chat.ChatScenarioResponse;
import com.historytalk.dto.chat.ChatSessionResponse;
import com.historytalk.dto.chat.CheckMessageRequest;
import com.historytalk.dto.chat.CreateChatSessionRequest;
import com.historytalk.dto.chat.GetMessagesResponse;
import com.historytalk.dto.chat.SendMessageRequest;
import com.historytalk.dto.chat.SendMessageResponse;
import com.historytalk.dto.chat.SpeechRequest;
import com.historytalk.entity.enums.EventEra;
import com.historytalk.entity.enums.FeatureCode;
import com.historytalk.security.RequiresFeature;
import com.historytalk.service.chat.ChatHistoryService;
import com.historytalk.service.chat.ChatSessionService;
import com.historytalk.service.chat.MessageService;
import com.historytalk.service.chat.AiServiceClient.SpeechStream;
import com.historytalk.service.speech.CharacterSpeechService;
import com.historytalk.utils.SecurityUtils;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springdoc.core.annotations.ParameterObject;
import org.springframework.data.domain.Pageable;
import org.springframework.data.web.PageableDefault;
import org.springframework.http.CacheControl;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.servlet.mvc.method.annotation.SseEmitter;
import org.springframework.web.servlet.mvc.method.annotation.StreamingResponseBody;

import java.io.InputStream;
import java.util.List;

@RestController
@RequestMapping("/api/v1/chat")
@RequiredArgsConstructor
@Tag(name = "Chat", description = "Chat sessions, messaging, and scenario catalog endpoints")
public class ChatController {

    private final ChatSessionService chatSessionService;
    private final MessageService messageService;
    private final ChatHistoryService chatHistoryService;
    private final CharacterSpeechService characterSpeechService;

    /**
     * GET /api/v1/chat/scenarios
     * Returns paginated list of chat scenarios (character + historical context pairs).
     */
    @GetMapping("/scenarios")
    @Operation(summary = "Get all chat scenarios (character + context pairs)",
               description = "Returns paginated list of chat scenarios with search, era filter and school scope awareness")
    public ResponseEntity<PaginatedApiResponse<ChatScenarioResponse>> getScenarios(
            @RequestParam(required = false) String search,
            @RequestParam(required = false) EventEra era,
            @ParameterObject @PageableDefault(size = 20) Pageable pageable) {

        PaginatedResponse<ChatScenarioResponse> response = chatSessionService.getScenarios(search, era, pageable);
        return ResponseEntity.ok(PaginatedApiResponse.of(response, "Lấy danh sách kịch bản thành công"));
    }

    /**
     * GET /v1/chat/sessions?contextId=&characterId=
     * Returns all sessions of the authenticated user filtered by context and character.
     */
    @GetMapping("/sessions")
    public ResponseEntity<ApiResponse<List<ChatSessionResponse>>> getSessions(
            @RequestParam(required = false) String characterId,
            @RequestParam(required = false) String contextId) {

        String userId = SecurityUtils.getUserId();
        List<ChatSessionResponse> sessions = chatSessionService.getSessions(userId, characterId);
        return ResponseEntity.ok(ApiResponse.success(sessions, "Lấy danh sách phiên trò chuyện thành công"));
    }

    /**
     * POST /v1/chat/sessions
     * Creates a new chat session for the authenticated user.
     */
    @PostMapping("/sessions")
    public ResponseEntity<ApiResponse<ChatSessionResponse>> createSession(
            @Valid @RequestBody CreateChatSessionRequest request) {

        String userId = SecurityUtils.getUserId();
        String userRole = SecurityUtils.getRoleName();
        ChatSessionResponse session = chatSessionService.createSession(userId, userRole, request);
        return ResponseEntity.status(HttpStatus.CREATED)
                .body(ApiResponse.success(session, "Tạo phiên trò chuyện thành công"));
    }

    /**
     * DELETE /v1/chat/sessions/{id}
     * Deletes a session owned by the authenticated user.
     */
    @DeleteMapping("/sessions/{id}")
    public ResponseEntity<Void> deleteSession(@PathVariable String id) {
        String userId = SecurityUtils.getUserId();
        String userRole = SecurityUtils.getRoleName();
        chatSessionService.deleteSession(id, userId, userRole);
        return ResponseEntity.noContent().build();
    }

    /**
     * PATCH /v1/chat/sessions/{id}/soft-delete
     * Soft deletes a session owned by the authenticated user.
     */
    @PatchMapping("/sessions/{id}/soft-delete")
    public ResponseEntity<ApiResponse<?>> softDeleteSession(@PathVariable String id) {
        String userId = SecurityUtils.getUserId();
        String userRole = SecurityUtils.getRoleName();
        chatSessionService.softDeleteSession(id, userId, userRole);
        return ResponseEntity.ok(ApiResponse.success(null, "Đã xóa phiên trò chuyện"));
    }

    /**
     * GET /v1/chat/sessions/{id}/messages
     * Returns all messages for a session owned by the authenticated user.
     */
    @GetMapping("/sessions/{id}/messages")
    public ResponseEntity<ApiResponse<GetMessagesResponse>> getMessages(@PathVariable String id) {
        String userId = SecurityUtils.getUserId();
        GetMessagesResponse result = messageService.getMessages(id, userId);
        return ResponseEntity.ok(ApiResponse.success(result, "Lấy danh sách tin nhắn thành công"));
    }

    /**
     * POST /v1/chat/tts
     * Reads text aloud in the character's own voice, so every device hears the same voice.
     */
    @RequiresFeature(FeatureCode.VOICE)
    @PostMapping("/tts")
    public ResponseEntity<byte[]> synthesizeSpeech(@Valid @RequestBody SpeechRequest request) {
        byte[] audio = characterSpeechService.synthesize(request.getCharacterId(), request.getText());
        return ResponseEntity.ok()
                .contentType(MediaType.parseMediaType("audio/wav"))
                .cacheControl(CacheControl.noStore())
                .body(audio);
    }

    /**
     * POST /v1/chat/tts/stream
     * Same voice as /chat/tts, but sends raw PCM while it is being generated so playback starts sooner.
     * The format is in the X-Audio-Format header, e.g. pcm_s16le;rate=24000;channels=1.
     */
    @RequiresFeature(FeatureCode.VOICE)
    @PostMapping("/tts/stream")
    public ResponseEntity<StreamingResponseBody> streamSpeech(@Valid @RequestBody SpeechRequest request) {
        SpeechStream speech = characterSpeechService.openStream(request.getCharacterId(), request.getText());
        StreamingResponseBody body = out -> {
            try (InputStream audio = speech.body()) {
                byte[] buffer = new byte[4096];
                int read;
                while ((read = audio.read(buffer)) != -1) {
                    out.write(buffer, 0, read);
                    out.flush();
                }
            }
        };
        return ResponseEntity.ok()
                .contentType(MediaType.APPLICATION_OCTET_STREAM)
                .header("X-Audio-Format", speech.format())
                .header("X-Accel-Buffering", "no")
                .cacheControl(CacheControl.noStore())
                .body(body);
    }

    /**
     * POST /v1/chat/messages/check
     * Checks a message before it is shown or sent. Saves nothing, calls no AI and costs no tokens.
     */
    @PostMapping("/messages/check")
    public ResponseEntity<ApiResponse<?>> checkMessage(@Valid @RequestBody CheckMessageRequest request) {
        messageService.checkMessageContent(request.getContent());
        return ResponseEntity.ok(ApiResponse.success(null, "Nội dung tin nhắn hợp lệ"));
    }

    /**
     * POST /v1/chat/messages
     * Sends a user message and receives an AI response.
     */
    @PostMapping("/messages")
    public ResponseEntity<ApiResponse<SendMessageResponse>> sendMessage(
            @Valid @RequestBody SendMessageRequest request) {

        String userId = SecurityUtils.getUserId();
        SendMessageResponse result = messageService.sendMessage(userId, request);
        return ResponseEntity.status(HttpStatus.CREATED)
                .body(ApiResponse.success(result, "Gửi tin nhắn thành công"));
    }

    /**
     * POST /v1/chat/messages/stream
     * Sends a user message and receives a streaming AI response (SSE).
     */
    @PostMapping(value = "/messages/stream", produces = org.springframework.http.MediaType.TEXT_EVENT_STREAM_VALUE)
    public SseEmitter sendMessageStream(
            @Valid @RequestBody SendMessageRequest request,
            jakarta.servlet.http.HttpServletResponse response) {

        // Disable Nginx and proxy buffering to ensure smooth character-by-character streaming
        response.setHeader("Cache-Control", "no-cache, no-transform");
        response.setHeader("X-Accel-Buffering", "no");
        response.setHeader("Connection", "keep-alive");

        String userId = SecurityUtils.getUserId();
        return messageService.sendMessageStream(userId, request);
    }

    /**
     * GET /v1/chat/history
     * Returns all chat sessions of the authenticated user grouped by historical context.
     */
    @GetMapping("/history")
    public ResponseEntity<ApiResponse<List<ChatHistoryGroupResponse>>> getChatHistory() {
        String userId = SecurityUtils.getUserId();
        List<ChatHistoryGroupResponse> history = chatHistoryService.getHistory(userId);
        return ResponseEntity.ok(ApiResponse.success(history, "Lấy lịch sử trò chuyện thành công"));
    }
}
