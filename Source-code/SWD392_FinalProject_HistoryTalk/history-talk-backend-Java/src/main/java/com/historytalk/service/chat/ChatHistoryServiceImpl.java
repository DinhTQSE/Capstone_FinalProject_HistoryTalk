package com.historytalk.service.chat;

import com.historytalk.dto.chat.ChatHistoryGroupResponse;
import com.historytalk.dto.chat.ChatHistorySessionItem;
import com.historytalk.entity.chat.ChatSession;
import com.historytalk.repository.ChatSessionRepository;
import com.historytalk.repository.MessageRepository;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDateTime;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.stream.Collectors;

@Service
@RequiredArgsConstructor
@Slf4j
public class ChatHistoryServiceImpl implements ChatHistoryService {

    private final ChatSessionRepository chatSessionRepository;
    private final MessageRepository messageRepository;

    @Transactional(readOnly = true)
    public List<ChatHistoryGroupResponse> getHistory(String userId) {
        log.info("Getting chat history for user={}", userId);

        List<ChatSession> sessions = chatSessionRepository.findAllByUserUid(UUID.fromString(userId), false);
        if (sessions.isEmpty()) {
            return List.of();
        }

        List<UUID> sessionIds = sessions.stream().map(ChatSession::getSessionId).toList();
        Map<UUID, Integer> countMap = new HashMap<>();
        Map<UUID, String> lastMsgMap = new HashMap<>();
        if (messageRepository != null) {
            for (Object[] row : messageRepository.countMessagesBySessionIds(sessionIds)) {
                countMap.put((UUID) row[0], ((Number) row[1]).intValue());
            }
            for (Object[] row : messageRepository.findLatestMessageContentBySessionIds(sessionIds)) {
                lastMsgMap.putIfAbsent((UUID) row[0], (String) row[1]);
            }
        }

        // Group by characterId
        Map<String, List<ChatSession>> grouped = sessions.stream()
                .filter(s -> s.getCharacter() != null)
                .collect(Collectors.groupingBy(
                        s -> s.getCharacter().getCharacterId().toString()));

        // Build response groups, sorted by max lastMessageAt DESC
        return grouped.entrySet().stream()
                .map(entry -> {
                    String characterId = entry.getKey();
                    List<ChatSession> groupSessions = entry.getValue();

                    // Sort sessions within group by lastMessageAt DESC (null last)
                    List<ChatHistorySessionItem> items = groupSessions.stream()
                            .sorted(Comparator.comparing(
                                    ChatSession::getLastMessageAt,
                                    Comparator.nullsLast(Comparator.reverseOrder())))
                            .map(s -> mapToSessionItem(
                                    s,
                                    lastMsgMap.get(s.getSessionId()),
                                    countMap.getOrDefault(s.getSessionId(), 0)))
                            .toList();

                    String characterName = groupSessions.get(0).getCharacter() != null 
                            ? groupSessions.get(0).getCharacter().getName() 
                            : "[Deleted Character]";

                    return ChatHistoryGroupResponse.builder()
                            .contextId(characterId) // we hijack this field so FE doesn't break
                            .contextName(characterName) // we hijack this field so FE doesn't break
                            .schoolContent(groupSessions.get(0).getCharacter() != null
                                    && groupSessions.get(0).getCharacter().getSchool() != null)
                            .sessions(items)
                            .build();
                })
                // Sort groups by latest lastMessageAt DESC
                .sorted(Comparator.comparing(
                        g -> g.getSessions().stream()
                                .map(ChatHistorySessionItem::getLastMessageAt)
                                .filter(t -> t != null)
                                .max(Comparator.naturalOrder())
                                .orElse(LocalDateTime.MIN),
                        Comparator.reverseOrder()))
                .toList();
    }

    private ChatHistorySessionItem mapToSessionItem(ChatSession session, String lastMessage, int messageCount) {
        return ChatHistorySessionItem.builder()
                .id(session.getSessionId().toString())
                .characterId(safeGetCharacterId(session))
                .characterName(safeGetCharacterName(session))
                .characterTitle(safeGetCharacterTitle(session))
                .characterImage(safeGetCharacterImage(session))
                .contextId(safeGetContextId(session))
                .contextName(safeGetContextName(session))
                .sessionTitle(session.getTitle())
                .lastMessage(lastMessage)
                .lastMessageAt(session.getLastMessageAt())
                .messageCount(messageCount)
                .mode(session.getMode().name())
                .build();
    }

    private String safeGetCharacterId(ChatSession session) {
        try {
            var c = session.getCharacter();
            return c != null ? c.getCharacterId().toString() : null;
        } catch (Exception e) { return null; }
    }

    private String safeGetCharacterName(ChatSession session) {
        try {
            var c = session.getCharacter();
            return c != null ? c.getName() : "[Deleted Character]";
        } catch (Exception e) { return "[Deleted Character]"; }
    }

    private String safeGetCharacterTitle(ChatSession session) {
        try {
            var c = session.getCharacter();
            return c != null ? c.getTitle() : null;
        } catch (Exception e) { return null; }
    }

    private String safeGetCharacterImage(ChatSession session) {
        try {
            var c = session.getCharacter();
            return c != null ? c.getImageUrl() : null;
        } catch (Exception e) { return null; }
    }

    private String safeGetContextId(ChatSession session) {
        try {
            var ctx = session.getHistoricalContext();
            return ctx != null ? ctx.getContextId().toString() : null;
        } catch (Exception e) { return null; }
    }

    private String safeGetContextName(ChatSession session) {
        try {
            var ctx = session.getHistoricalContext();
            return ctx != null ? ctx.getName() : "[Deleted Context]";
        } catch (Exception e) { return "[Deleted Context]"; }
    }
}
