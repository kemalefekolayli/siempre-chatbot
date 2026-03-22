package com.siemprechatbot.chat;

import com.siemprechatbot.chat.dto.ChatRequest;
import com.siemprechatbot.chat.dto.ChatResponse;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

@Slf4j
@RestController
@RequestMapping("/api/chat")
@RequiredArgsConstructor
public class ChatController {

    private final ChatService chatService;

    // Simple IP-based rate limiting: max 10 requests per minute
    private final Map<String, long[]> rateLimitMap = new ConcurrentHashMap<>();
    private static final int MAX_REQUESTS = 10;
    private static final long WINDOW_MS = 60_000;

    @PostMapping
    public ResponseEntity<?> chat(
            @RequestBody ChatRequest request,
            @RequestHeader(value = "X-Forwarded-For", required = false) String forwardedFor,
            @RequestHeader(value = "X-Real-IP", required = false) String realIp) {

        // Rate limiting
        String clientIp = forwardedFor != null ? forwardedFor.split(",")[0].trim()
                : (realIp != null ? realIp : "unknown");

        if (!checkRateLimit(clientIp)) {
            String msg = "tr".equals(request.getLanguage())
                    ? "Çok fazla mesaj gönderdiniz. Lütfen bir dakika bekleyin."
                    : "Too many messages. Please wait a minute.";
            return ResponseEntity.status(429)
                    .body(new ChatResponse(msg, System.currentTimeMillis()));
        }

        if (request.getMessage() == null || request.getMessage().isBlank()) {
            String msg = "tr".equals(request.getLanguage())
                    ? "Lütfen bir mesaj yazın."
                    : "Please enter a message.";
            return ResponseEntity.badRequest()
                    .body(new ChatResponse(msg, System.currentTimeMillis()));
        }

        log.info("Chat request from {} - lang: {}", clientIp, request.getLanguage());
        ChatResponse response = chatService.chat(request);
        return ResponseEntity.ok(response);
    }

    private boolean checkRateLimit(String ip) {
        long now = System.currentTimeMillis();
        rateLimitMap.compute(ip, (key, window) -> {
            if (window == null) {
                return new long[]{now, 1};
            }
            if (now - window[0] > WINDOW_MS) {
                return new long[]{now, 1};
            }
            window[1]++;
            return window;
        });

        long[] window = rateLimitMap.get(ip);
        return window != null && window[1] <= MAX_REQUESTS;
    }
}
