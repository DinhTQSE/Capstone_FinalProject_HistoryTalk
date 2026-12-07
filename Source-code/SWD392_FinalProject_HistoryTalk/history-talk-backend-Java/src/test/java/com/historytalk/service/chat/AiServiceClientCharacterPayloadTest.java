package com.historytalk.service.chat;

import com.historytalk.entity.character.Character;
import com.historytalk.entity.historicalContext.HistoricalContext;
import org.junit.jupiter.api.Test;

import java.util.LinkedHashSet;
import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

/** The prompt and the AI's document search only get the linked contexts the person chatting may see. */
class AiServiceClientCharacterPayloadTest {

    private final HistoricalContext shared = HistoricalContext.builder()
            .contextId(UUID.randomUUID()).name("Chiến thắng Bạch Đằng").description("Mở cho toàn trường").build();
    private final HistoricalContext otherClass = HistoricalContext.builder()
            .contextId(UUID.randomUUID()).name("Bối cảnh riêng 10A1").description("Chỉ lớp 10A1").build();
    private final Character character = Character.builder()
            .characterId(UUID.randomUUID())
            .name("Ngô Quyền")
            .background("Người đánh bại quân Nam Hán")
            .historicalContexts(new LinkedHashSet<>(List.of(shared, otherClass)))
            .build();

    @Test
    void hiddenContextsStayOutOfThePromptAndTheSearch() {
        AiServiceClient.CharacterPayload payload = AiServiceClient.buildCharacterPayload(character, shared::equals);

        assertThat(payload.contexts()).extracting(AiServiceClient.ContextSummaryPayload::contextId)
                .containsExactly(shared.getContextId().toString());
        assertThat(payload.background()).contains("Chiến thắng Bạch Đằng").doesNotContain("10A1");
    }

    @Test
    void noVisibleContextLeavesTheBackgroundAsWritten() {
        AiServiceClient.CharacterPayload payload = AiServiceClient.buildCharacterPayload(character, ctx -> false);

        assertThat(payload.contexts()).isNull();
        assertThat(payload.background()).isEqualTo("Người đánh bại quân Nam Hán");
    }
}
