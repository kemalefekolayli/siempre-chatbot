package com.siemprechatbot.chat.dto;

import lombok.Data;
import java.util.List;

@Data
public class ChatRequest {
    private String message;
    private String language = "tr";
    private List<ChatMessageDto> history;
}
