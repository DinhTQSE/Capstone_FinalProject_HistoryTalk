package com.historytalk.service.chat;

import com.fasterxml.jackson.annotation.JsonProperty;
import com.historytalk.exception.InvalidRequestException;
import com.historytalk.exception.SystemException;
import com.historytalk.repository.ChatSessionRepository;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.scheduling.annotation.Async;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.client.HttpClientErrorException;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientException;
import com.fasterxml.jackson.databind.ObjectMapper;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.util.Base64;
import java.util.List;
import java.util.UUID;
import java.util.function.Consumer;
import java.util.stream.Stream;

@Service
@Slf4j
public class AiServiceClient {

        private final RestClient restClient;
        private final ChatSessionRepository chatSessionRepository;
        private final AiMetricsService aiMetricsService;
        private final ObjectMapper objectMapper;

        public AiServiceClient(
                        @Value("${AI_SERVICE_URL:http://localhost:8001}") String aiServiceUrl,
                        @Value("${AI_SERVICE_USERNAME:}") String aiServiceUsername,
                        @Value("${AI_SERVICE_PASSWORD:}") String aiServicePassword,
                        ChatSessionRepository chatSessionRepository,
                        AiMetricsService aiMetricsService,
                        ObjectMapper objectMapper,
                        RestClient.Builder restClientBuilder) {
                org.springframework.http.client.SimpleClientHttpRequestFactory factory = new org.springframework.http.client.SimpleClientHttpRequestFactory();
                factory.setConnectTimeout(60000); // 60s
                factory.setReadTimeout(180000); // 3 minutes

                RestClient.Builder builder = restClientBuilder
                                .requestFactory(factory)
                                .baseUrl(aiServiceUrl);

                this.aiServiceUrlStr = aiServiceUrl;
                
                String authHeader = null;
                // Add Basic Auth header if credentials are configured (e.g. Nginx auth_basic)
                if (aiServiceUsername != null && !aiServiceUsername.isBlank()) {
                        String credentials = Base64.getEncoder().encodeToString(
                                        (aiServiceUsername + ":" + aiServicePassword).getBytes(StandardCharsets.UTF_8));
                        authHeader = "Basic " + credentials;
                        builder.defaultHeader(HttpHeaders.AUTHORIZATION, authHeader);
                        log.info("AI service client configured with Basic Auth for user: {}", aiServiceUsername);
                }
                this.basicAuthHeader = authHeader;

                this.restClient = builder.build();
                this.chatSessionRepository = chatSessionRepository;
                this.aiMetricsService = aiMetricsService;
                this.objectMapper = objectMapper;
                this.javaHttpClient = HttpClient.newBuilder()
                                .version(HttpClient.Version.HTTP_1_1)
                                .build();
        }

        private final String aiServiceUrlStr;
        private final String basicAuthHeader;
        private final HttpClient javaHttpClient;

        // ── Inner payload types ────────────────────────────────────────────────

        public record ContextSummaryPayload(
                        @JsonProperty("contextId") String contextId,
                        @JsonProperty("name") String name) {
        }

        public record CharacterPayload(
                        @JsonProperty("characterId") String characterId,
                        @JsonProperty("name") String name,
                        @JsonProperty("title") String title,
                        @JsonProperty("background") String background,
                        @JsonProperty("personality") String personality,
                        @JsonProperty("lifespan") String lifespan,
                        @JsonProperty("contexts") List<ContextSummaryPayload> contexts,
                        @JsonProperty("selfPronoun") String selfPronoun,
                        @JsonProperty("addressPronoun") String addressPronoun) {
        }

        /** Each context only needs a short reminder; the documents carry the details. */
        private static final int MAX_CONTEXT_DESCRIPTION_CHARS = 200;

        public record ContextPayload(
                        @JsonProperty("contextId") String contextId,
                        @JsonProperty("name") String name,
                        @JsonProperty("description") String description,
                        @JsonProperty("era") String era,
                        @JsonProperty("year") Integer year,
                        @JsonProperty("startYear") Integer startYear,
                        @JsonProperty("endYear") Integer endYear,
                        @JsonProperty("isBC") Boolean isBC,
                        @JsonProperty("location") String location) {
        }

        public record ImageToDescribeDto(
                        @JsonProperty("image_base64") String imageBase64,
                        @JsonProperty("caption") String caption,
                        @JsonProperty("page_number") Integer pageNumber) {
        }

        public record DescribedImageDto(
                        @JsonProperty("page_number") Integer pageNumber,
                        @JsonProperty("caption") String caption,
                        @JsonProperty("description_block") String descriptionBlock) {
        }

        record DescribeImagesRequest(
                        @JsonProperty("images") List<ImageToDescribeDto> images) {
        }

        record DescribeImagesResponse(
                        @JsonProperty("success") boolean success,
                        @JsonProperty("data") List<DescribedImageDto> data) {
        }


        public record MessageHistoryItem(
                        @JsonProperty("role") String role,
                        @JsonProperty("content") String content) {
        }

        public record AiChatResult(String message, List<String> suggestedQuestions,
                        List<String> quotesUsed,
                        AiMetricsService.TokenUsage tokenUsage) {
        }

        public record ExamQuestionResult(
                        @JsonProperty("question") String question,
                        @JsonProperty("expectedAnswer") String expectedAnswer,
                        @JsonProperty("sourceExcerpt") String sourceExcerpt,
                        @JsonProperty("tokenUsage") AiMetricsService.TokenUsage tokenUsage) {
        }

        public record ExamTurnRequest(
                        @JsonProperty("characterId") String characterId,
                        @JsonProperty("contextId") String contextId,
                        @JsonProperty("characterData") CharacterPayload characterData,
                        @JsonProperty("contextData") ContextPayload contextData,
                        @JsonProperty("question") String question,
                        @JsonProperty("expectedAnswer") String expectedAnswer,
                        @JsonProperty("sourceExcerpt") String sourceExcerpt,
                        @JsonProperty("answer") String answer,
                        @JsonProperty("askedQuestions") List<String> askedQuestions,
                        @JsonProperty("usedSources") List<String> usedSources,
                        @JsonProperty("askNext") boolean askNext,
                        @JsonProperty("sourcePool") List<String> sourcePool,
                        @JsonProperty("askedAnswers") List<String> askedAnswers) {
        }

        // ── Internal request / response records ───────────────────────────────

        record ChatRequest(
                        @JsonProperty("characterId") String characterId,
                        @JsonProperty("contextId") String contextId,
                        @JsonProperty("userMessage") String userMessage,
                        @JsonProperty("messageHistory") List<MessageHistoryItem> messageHistory,
                        @JsonProperty("characterData") CharacterPayload characterData,
                        @JsonProperty("contextData") ContextPayload contextData,
                        @JsonProperty("skipSuggestions") boolean skipSuggestions) {
        }

        record ChatResponseData(
                        @JsonProperty("message") String message,
                        @JsonProperty("suggestedQuestions") List<String> suggestedQuestions,
                        @JsonProperty("quotes_used") List<String> quotesUsed,
                        @JsonProperty("tokenUsage") AiMetricsService.TokenUsage tokenUsage) {
        }

        record ChatApiResponse(
                        @JsonProperty("success") boolean success,
                        @JsonProperty("data") ChatResponseData data) {
        }

        record GenerateTitleRequest(
                        @JsonProperty("characterId") String characterId,
                        @JsonProperty("contextId") String contextId,
                        @JsonProperty("firstUserMessage") String firstUserMessage,
                        @JsonProperty("firstAssistantMessage") String firstAssistantMessage,
                        @JsonProperty("characterData") CharacterPayload characterData,
                        @JsonProperty("contextData") ContextPayload contextData) {
        }

        record GenerateTitleData(
                        @JsonProperty("title") String title,
                        @JsonProperty("tokenUsage") AiMetricsService.TokenUsage tokenUsage) {
        }

        record GenerateTitleApiResponse(
                        @JsonProperty("success") boolean success,
                        @JsonProperty("data") GenerateTitleData data) {
        }

        record ExamQuestionRequest(
                        @JsonProperty("characterId") String characterId,
                        @JsonProperty("contextId") String contextId,
                        @JsonProperty("characterData") CharacterPayload characterData,
                        @JsonProperty("contextData") ContextPayload contextData,
                        @JsonProperty("askedQuestions") List<String> askedQuestions,
                        @JsonProperty("usedSources") List<String> usedSources,
                        @JsonProperty("sourcePool") List<String> sourcePool) {
        }

        record ExamQuestionApiResponse(
                        @JsonProperty("success") boolean success,
                        @JsonProperty("data") ExamQuestionResult data) {
        }

        /** Raw 16-bit mono PCM; format looks like "pcm_s16le;rate=24000;channels=1". */
        public record SpeechStream(java.io.InputStream body, String format) {
        }

        record SpeechRequest(
                        @JsonProperty("text") String text,
                        @JsonProperty("voice") String voice) {
        }

        record ProcessDocumentRequest(
                        @JsonProperty("doc_id") String docId,
                        @JsonProperty("entity_id") String entityId,
                        @JsonProperty("content") String content) {
        }

        // ── Public methods ────────────────────────────────────────────────────

        /**
         * Calls BE-Python POST /v1/ai/chat.
         * Passes characterData and contextData to skip the Python→Java callback.
         */
        public AiChatResult chat(
                        String characterId,
                        String contextId,
                        String userMessage,
                        List<MessageHistoryItem> messageHistory,
                        CharacterPayload characterData,
                        ContextPayload contextData,
                        boolean skipSuggestions) {

                ChatRequest request = new ChatRequest(characterId, contextId, userMessage,
                                messageHistory, characterData, contextData, skipSuggestions);
                try {
                        ChatApiResponse response = restClient.post()
                                        .uri("/v1/ai/chat")
                                        .contentType(MediaType.APPLICATION_JSON)
                                        .body(request)
                                        .retrieve()
                                        .body(ChatApiResponse.class);

                        if (response == null || response.data() == null) {
                                throw new SystemException("Phản hồi trống từ dịch vụ AI");
                        }

                        log.info("Received from Python AI: tokenUsage={}", response.data().tokenUsage());

                        aiMetricsService.recordRequest("chat", "success");
                        aiMetricsService.recordTokens(response.data().tokenUsage());
                        return new AiChatResult(response.data().message(), response.data().suggestedQuestions(),
                                        response.data().quotesUsed(),
                                        response.data().tokenUsage());
                } catch (RestClientException e) {
                        aiMetricsService.recordRequest("chat", "failure");
                        log.error("AI service /chat call failed: {}", e.getMessage());
                        throw new SystemException("Dịch vụ AI không khả dụng: " + e.getMessage());
                }
        }

        /**
         * Calls BE-Python POST /v1/ai/chat/stream asynchronously.
         */
        public void streamChat(
                        String characterId,
                        String contextId,
                        String userMessage,
                        List<MessageHistoryItem> messageHistory,
                        CharacterPayload characterData,
                        ContextPayload contextData,
                        boolean skipSuggestions,
                        Consumer<String> onData,
                        Runnable onComplete,
                        Consumer<Throwable> onError) {
            
            ChatRequest requestPayload = new ChatRequest(characterId, contextId, userMessage,
                            messageHistory, characterData, contextData, skipSuggestions);
            streamSse("/v1/ai/chat/stream", requestPayload, "chat_stream", onData, onComplete, onError);
        }

        /**
         * Calls BE-Python POST /v1/ai/exam/turn/stream asynchronously. Text events are the feedback and the
         * next question; the metadata event holds the verdict and the next answer key, so it must not be forwarded.
         */
        public void streamExamTurn(
                        ExamTurnRequest requestPayload,
                        Consumer<String> onData,
                        Runnable onComplete,
                        Consumer<Throwable> onError) {
            streamSse("/v1/ai/exam/turn/stream", requestPayload, "exam_turn_stream", onData, onComplete, onError);
        }

        private void streamSse(
                        String path,
                        Object requestPayload,
                        String metric,
                        Consumer<String> onData,
                        Runnable onComplete,
                        Consumer<Throwable> onError) {
            try {
                String requestBody = objectMapper.writeValueAsString(requestPayload);
                HttpRequest.Builder reqBuilder = HttpRequest.newBuilder()
                        .uri(URI.create(this.aiServiceUrlStr + path))
                        .header("Content-Type", "application/json")
                        .POST(HttpRequest.BodyPublishers.ofString(requestBody, StandardCharsets.UTF_8));
                
                if (this.basicAuthHeader != null) {
                    reqBuilder.header(HttpHeaders.AUTHORIZATION, this.basicAuthHeader);
                }
                
                HttpRequest request = reqBuilder.build();
                
                javaHttpClient.sendAsync(request, HttpResponse.BodyHandlers.ofLines())
                    .thenAccept(response -> {
                        if (response.statusCode() >= 400) {
                            String errorBody = "";
                            try (Stream<String> lines = response.body()) {
                                errorBody = lines.collect(java.util.stream.Collectors.joining("\n"));
                            } catch (Exception ignored) {}
                            aiMetricsService.recordRequest(metric, "failure");
                            onError.accept(new SystemException("Luồng phản hồi AI thất bại với mã trạng thái " + response.statusCode() + ". Nội dung: " + errorBody));
                            return;
                        }
                        try (Stream<String> lines = response.body()) {
                            lines.forEach(line -> {
                                if (line != null && !line.isBlank()) {
                                    onData.accept(line);
                                }
                            });
                        } catch (Exception e) {
                            onError.accept(e);
                            return;
                        }
                        aiMetricsService.recordRequest(metric, "success");
                        onComplete.run();
                    })
                    .exceptionally(ex -> {
                        aiMetricsService.recordRequest(metric, "failure");
                        onError.accept(ex);
                        return null;
                    });
            } catch (Exception e) {
                onError.accept(e);
            }
        }

        /**
         * Calls BE-Python POST /v1/ai/exam/question.
         * The result holds the answer key, so callers must not expose it to the learner.
         */
        public ExamQuestionResult generateExamQuestion(
                        String characterId,
                        String contextId,
                        CharacterPayload characterData,
                        ContextPayload contextData,
                        List<String> askedQuestions,
                        List<String> usedSources,
                        List<String> sourcePool) {

                ExamQuestionRequest request = new ExamQuestionRequest(characterId, contextId, characterData,
                                contextData, askedQuestions, usedSources, sourcePool);
                try {
                        ExamQuestionApiResponse response = restClient.post()
                                        .uri("/v1/ai/exam/question")
                                        .contentType(MediaType.APPLICATION_JSON)
                                        .body(request)
                                        .retrieve()
                                        .body(ExamQuestionApiResponse.class);

                        if (response == null || response.data() == null) {
                                throw new SystemException("Phản hồi trống từ dịch vụ AI");
                        }

                        aiMetricsService.recordRequest("exam_question", "success");
                        aiMetricsService.recordTokens(response.data().tokenUsage());
                        return response.data();
                } catch (HttpClientErrorException.UnprocessableEntity e) {
                        aiMetricsService.recordRequest("exam_question", "failure");
                        throw new InvalidRequestException("Nhân vật này chưa có đủ tư liệu để vấn đáp.");
                } catch (RestClientException e) {
                        aiMetricsService.recordRequest("exam_question", "failure");
                        log.error("AI service /exam/question call failed: {}", e.getMessage());
                        throw new SystemException("Dịch vụ AI không khả dụng: " + e.getMessage());
                }
        }

        /** Status and JSON body of an authoring call, passed back to the editor as they are. */
        public record AuthoringResponse(int status, String body) {
        }

        /** A full story draft written synchronously can take minutes on a local model. */
        private static final java.time.Duration AUTHORING_TIMEOUT = java.time.Duration.ofMinutes(4);

        /**
         * Calls one of the BE-Python authoring endpoints (story scripts, battle-map plans, jobs).
         * Errors from the AI service are returned rather than thrown, so the editor sees why a draft failed.
         */
        public AuthoringResponse forwardAuthoring(String method, String path, String jsonBody) {
                HttpRequest.Builder builder = HttpRequest.newBuilder()
                                .uri(URI.create(this.aiServiceUrlStr + path))
                                .timeout(AUTHORING_TIMEOUT)
                                .header("Content-Type", "application/json")
                                .method(method, jsonBody == null
                                                ? HttpRequest.BodyPublishers.noBody()
                                                : HttpRequest.BodyPublishers.ofString(jsonBody, StandardCharsets.UTF_8));
                if (this.basicAuthHeader != null) {
                        builder.header(HttpHeaders.AUTHORIZATION, this.basicAuthHeader);
                }
                try {
                        HttpResponse<String> response = javaHttpClient.send(builder.build(),
                                        HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8));
                        aiMetricsService.recordRequest("authoring", response.statusCode() >= 500 ? "failure" : "success");
                        return new AuthoringResponse(response.statusCode(), response.body());
                } catch (java.io.IOException e) {
                        aiMetricsService.recordRequest("authoring", "failure");
                        log.error("AI service authoring call {} failed: {}", path, e.getMessage());
                        throw new SystemException("Dịch vụ AI không khả dụng. Vui lòng thử lại sau.");
                } catch (InterruptedException e) {
                        Thread.currentThread().interrupt();
                        throw new SystemException("Yêu cầu tới dịch vụ AI bị gián đoạn.");
                }
        }

        /**
         * Calls BE-Python POST /v1/ai/tts and returns a WAV file.
         */
        public byte[] synthesizeSpeech(String text, String voice) {
                try {
                        byte[] audio = restClient.post()
                                        .uri("/v1/ai/tts")
                                        .contentType(MediaType.APPLICATION_JSON)
                                        .body(new SpeechRequest(text, voice))
                                        .retrieve()
                                        .body(byte[].class);

                        if (audio == null || audio.length == 0) {
                                throw new SystemException("Dịch vụ giọng đọc không trả về âm thanh");
                        }

                        aiMetricsService.recordRequest("tts", "success");
                        return audio;
                } catch (RestClientException e) {
                        aiMetricsService.recordRequest("tts", "failure");
                        log.error("AI service /tts call failed: {}", e.getMessage());
                        throw new SystemException("Dịch vụ giọng đọc đang không khả dụng. Vui lòng thử lại sau.");
                }
        }

        /**
         * Calls BE-Python POST /v1/ai/tts/stream. The caller must close the returned stream.
         */
        public SpeechStream openSpeechStream(String text, String voice) {
                try {
                        HttpRequest.Builder requestBuilder = HttpRequest.newBuilder()
                                        .uri(URI.create(this.aiServiceUrlStr + "/v1/ai/tts/stream"))
                                        .timeout(java.time.Duration.ofSeconds(120))
                                        .header("Content-Type", "application/json")
                                        .POST(HttpRequest.BodyPublishers.ofString(
                                                        objectMapper.writeValueAsString(new SpeechRequest(text, voice)),
                                                        StandardCharsets.UTF_8));
                        if (this.basicAuthHeader != null) {
                                requestBuilder.header(HttpHeaders.AUTHORIZATION, this.basicAuthHeader);
                        }

                        HttpResponse<java.io.InputStream> response = javaHttpClient.send(
                                        requestBuilder.build(), HttpResponse.BodyHandlers.ofInputStream());
                        if (response.statusCode() >= 400) {
                                response.body().close();
                                throw new SystemException("Dịch vụ giọng đọc đang không khả dụng. Vui lòng thử lại sau.");
                        }

                        aiMetricsService.recordRequest("tts_stream", "success");
                        String format = response.headers().firstValue("X-Audio-Format")
                                        .orElse("pcm_s16le;rate=24000;channels=1");
                        return new SpeechStream(response.body(), format);
                } catch (java.io.IOException e) {
                        aiMetricsService.recordRequest("tts_stream", "failure");
                        log.error("AI service /tts/stream call failed: {}", e.getMessage());
                        throw new SystemException("Dịch vụ giọng đọc đang không khả dụng. Vui lòng thử lại sau.");
                } catch (InterruptedException e) {
                        Thread.currentThread().interrupt();
                        throw new SystemException("Dịch vụ giọng đọc đang không khả dụng. Vui lòng thử lại sau.");
                }
        }

        /**
         * Calls BE-Python POST /v1/ai/generate-title asynchronously (fire-and-forget).
         * Updates the session title in DB after receiving the response.
         */
        @Async
        @Transactional
        public void generateTitleAsync(
                        String sessionId,
                        String characterId,
                        String contextId,
                        String firstUserMessage,
                        String firstAssistantMessage,
                        CharacterPayload characterData,
                        ContextPayload contextData) {

                try {
                        GenerateTitleRequest request = new GenerateTitleRequest(
                                        characterId, contextId, firstUserMessage, firstAssistantMessage,
                                        characterData, contextData);

                        GenerateTitleApiResponse response = restClient.post()
                                        .uri("/v1/ai/generate-title")
                                        .contentType(MediaType.APPLICATION_JSON)
                                        .body(request)
                                        .retrieve()
                                        .body(GenerateTitleApiResponse.class);

                        if (response != null && response.data() != null) {
                                aiMetricsService.recordRequest("generate_title", "success");
                                aiMetricsService.recordTokens(response.data().tokenUsage());
                                String title = response.data().title();
                                chatSessionRepository.findById(UUID.fromString(sessionId)).ifPresent(session -> {
                                        session.setTitle(title);
                                        chatSessionRepository.save(session);
                                        log.info("Session {} title updated to: {}", sessionId, title);
                                });
                        }
                } catch (Exception e) {
                        aiMetricsService.recordRequest("generate_title", "failure");
                        log.warn("Failed to generate title for session {}: {}", sessionId, e.getMessage());
                }
        }

        /**
         * Calls BE-Python POST /v1/ai/documents/process asynchronously.
         * Chunks and embeds the document content into Supabase Vector DB.
         */
        @Async
        public void processDocumentAsync(String docId, String entityId, String content) {
                processDocument(docId, entityId, content);
        }

        /**
         * Synchronous form of {@link #processDocumentAsync}, used by the retry job.
         *
         * @return true when the AI service indexed the document
         */
        public boolean processDocument(String docId, String entityId, String content) {
                ProcessDocumentRequest request = new ProcessDocumentRequest(docId, entityId, content);
                try {
                        log.info("Calling AI service to process document: {}", docId);
                        restClient.post()
                                        .uri("/v1/ai/documents/process")
                                        .contentType(MediaType.APPLICATION_JSON)
                                        .body(request)
                                        .retrieve()
                                        .toBodilessEntity();
                        aiMetricsService.recordRequest("process_document", "success");
                        log.info("Successfully sent document {} for AI processing", docId);
                        return true;
                } catch (RestClientException e) {
                        aiMetricsService.recordRequest("process_document", "failure");
                        log.error("AI service /documents/process call failed for doc {}: {}", docId, e.getMessage());
                        return false;
                }
        }

        /**
         * Calls BE-Python DELETE /v1/ai/documents/{docId} asynchronously.
         * Deletes the document's chunks from Supabase Vector DB.
         */
        @Async
        public void deleteDocumentAsync(String docId) {
                try {
                        log.info("Calling AI service to delete document chunks: {}", docId);
                        restClient.delete()
                                        .uri("/v1/ai/documents/" + docId)
                                        .retrieve()
                                        .toBodilessEntity();
                        aiMetricsService.recordRequest("delete_document", "success");
                        log.info("Successfully requested AI deletion for document {}", docId);
                } catch (RestClientException e) {
                        aiMetricsService.recordRequest("delete_document", "failure");
                        log.error("AI service DELETE /documents call failed for doc {}: {}", docId, e.getMessage());
                }
        }

        /**
         * Calls BE-Python POST /v1/ai/documents/describe-images.
         * Enriches historical maps and artifacts via Vision Model.
         */
        public List<DescribedImageDto> describeImages(List<ImageToDescribeDto> images) {
                if (images == null || images.isEmpty()) {
                        return List.of();
                }
                DescribeImagesRequest request = new DescribeImagesRequest(images);
                try {
                        log.info("Calling AI service to describe {} images", images.size());
                        DescribeImagesResponse response = restClient.post()
                                        .uri("/v1/ai/documents/describe-images")
                                        .contentType(MediaType.APPLICATION_JSON)
                                        .body(request)
                                        .retrieve()
                                        .body(DescribeImagesResponse.class);

                        if (response != null && response.data() != null) {
                                aiMetricsService.recordRequest("describe_images", "success");
                                return response.data();
                        }
                        return List.of();
                } catch (RestClientException e) {
                        aiMetricsService.recordRequest("describe_images", "failure");
                        log.error("AI service /documents/describe-images call failed: {}", e.getMessage());
                        return List.of();
                }
        }

        /**
         * Build CharacterPayload from a Character entity.
         */
        public void recordStreamTokens(int promptTokens, int completionTokens) {
                if (promptTokens > 0 || completionTokens > 0) {
                        aiMetricsService.recordTokens(new AiMetricsService.TokenUsage(
                                        "ollama", "gemma2", promptTokens, completionTokens, promptTokens + completionTokens));
                }
        }

        /**
         * @param visibleContext keeps only the linked contexts the person talking may see: their names and
         *                       descriptions go into the prompt and their ids scope the AI's document search.
         */
        public static CharacterPayload buildCharacterPayload(
                        com.historytalk.entity.character.Character c,
                        java.util.function.Predicate<com.historytalk.entity.historicalContext.HistoricalContext> visibleContext) {
                String born = "";
                if (c.getBornYear() != null) {
                        born = (c.getBornDay() != null ? c.getBornDay() + "/" : "") +
                                        (c.getBornMonth() != null ? c.getBornMonth() + "/" : "") +
                                        c.getBornYear() +
                                        (Boolean.TRUE.equals(c.getIsBornBc()) ? " BC" : "");
                }
                String died = "";
                if (c.getDeathYear() != null) {
                        died = (c.getDeathDay() != null ? c.getDeathDay() + "/" : "") +
                                        (c.getDeathMonth() != null ? c.getDeathMonth() + "/" : "") +
                                        c.getDeathYear() +
                                        (Boolean.TRUE.equals(c.getIsDeathBc()) ? " BC" : "");
                }
                String lifespan = null;
                if (!born.isEmpty() || !died.isEmpty()) {
                        lifespan = born + " - " + died;
                }
                String enhancedBackground = c.getBackground() != null ? c.getBackground() : "";
                List<ContextSummaryPayload> contexts = null;
                List<com.historytalk.entity.historicalContext.HistoricalContext> linked = c.getHistoricalContexts() == null
                                ? List.of()
                                : c.getHistoricalContexts().stream().filter(visibleContext).toList();
                if (!linked.isEmpty()) {
                        enhancedBackground += "\n\nCác sự kiện/bối cảnh lịch sử đã tham gia:\n";
                        contexts = new java.util.ArrayList<>();
                        for (com.historytalk.entity.historicalContext.HistoricalContext ctx : linked) {
                                String description = ctx.getDescription() != null ? ctx.getDescription().strip() : "";
                                if (description.length() > MAX_CONTEXT_DESCRIPTION_CHARS) {
                                        description = description.substring(0, MAX_CONTEXT_DESCRIPTION_CHARS) + "...";
                                }
                                enhancedBackground += "- " + ctx.getName() + ": " + description + "\n";
                                contexts.add(new ContextSummaryPayload(ctx.getContextId().toString(), ctx.getName()));
                        }
                }

                return new CharacterPayload(
                                c.getCharacterId().toString(),
                                c.getName(),
                                c.getTitle(),
                                enhancedBackground,
                                c.getPersonality(),
                                lifespan,
                                contexts,
                                com.historytalk.service.character.CharacterPronouns.selfOf(c),
                                com.historytalk.service.character.CharacterPronouns.addressOf(c));
        }

        /**
         * Build ContextPayload from a HistoricalContext entity.
         */
        public static ContextPayload buildContextPayload(
                        com.historytalk.entity.historicalContext.HistoricalContext ctx) {
                return new ContextPayload(
                                ctx.getContextId().toString(),
                                ctx.getName(),
                                ctx.getDescription(),
                                ctx.getEra() != null ? ctx.getEra().name() : null,
                                ctx.getYear(),
                                ctx.getStartYear(),
                                ctx.getEndYear(),
                                ctx.getIsBC(),
                                ctx.getLocation());
        }

        public boolean isHealthy() {
                try {
                        HttpRequest.Builder reqBuilder = HttpRequest.newBuilder()
                                        .uri(URI.create(this.aiServiceUrlStr + "/health"))
                                        .timeout(java.time.Duration.ofSeconds(3))
                                        .GET();
                        if (this.basicAuthHeader != null) {
                                reqBuilder.header(HttpHeaders.AUTHORIZATION, this.basicAuthHeader);
                        }
                        HttpResponse<Void> resp = this.javaHttpClient.send(
                                        reqBuilder.build(), HttpResponse.BodyHandlers.discarding());
                        return resp.statusCode() >= 200 && resp.statusCode() < 300;
                } catch (Exception e) {
                        log.debug("AI service health check failed: {}", e.getMessage());
                        return false;
                }
        }
}
