package com.historytalk.dto.chat;

import com.fasterxml.jackson.annotation.JsonProperty;
import lombok.Builder;
import lombok.Getter;

import java.util.List;

@Getter
@Builder
public class ChatHistoryGroupResponse {

    @JsonProperty("contextId")
    private String contextId;

    @JsonProperty("contextName")
    private String contextName;

    /** The character is a school's own (made by a teacher), not HistoryTalk's: tells same-name groups apart. */
    @JsonProperty("schoolContent")
    private boolean schoolContent;

    @JsonProperty("sessions")
    private List<ChatHistorySessionItem> sessions;
}
