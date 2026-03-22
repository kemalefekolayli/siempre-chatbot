package com.siemprechatbot.chat;

import com.siemprechatbot.chat.dto.ChatMessageDto;
import com.siemprechatbot.chat.dto.ChatRequest;
import com.siemprechatbot.chat.dto.ChatResponse;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;
import org.springframework.web.reactive.function.client.WebClient;

import java.util.*;

@Slf4j
@Service
public class ChatService {

    private final WebClient webClient;

    @Value("${claude.api-key}")
    private String apiKey;

    @Value("${claude.model}")
    private String model;

    @Value("${siempre.backend-url}")
    private String backendUrl;

    public ChatService(WebClient webClient) {
        this.webClient = webClient;
    }

    public ChatResponse chat(ChatRequest request) {
        String lang = request.getLanguage() != null ? request.getLanguage() : "tr";
        String systemPrompt = buildSystemPrompt(lang);

        // Build messages array
        List<Map<String, String>> messages = new ArrayList<>();

        // Add conversation history
        if (request.getHistory() != null) {
            for (ChatMessageDto msg : request.getHistory()) {
                messages.add(Map.of("role", msg.getRole(), "content", msg.getContent()));
            }
        }

        // Add current user message
        messages.add(Map.of("role", "user", "content", request.getMessage()));

        // Call Claude API
        String reply = callClaudeApi(systemPrompt, messages);

        return new ChatResponse(reply, System.currentTimeMillis());
    }

    private String buildSystemPrompt(String lang) {
        // Fetch some tour data from the main backend for context
        String tourContext = fetchTourContext(lang);

        if ("en".equals(lang)) {
            return "You are Siempre Tour's travel assistant. You help users find tours, " +
                    "recommend destinations, and answer general travel questions. " +
                    "Be friendly, concise, and helpful. " +
                    "When recommending tours, use the data below. " +
                    "If a user wants to book, direct them to the tour detail page. " +
                    "Do not make up tours that don't exist in our catalog.\n\n" +
                    "Available tours:\n" + tourContext;
        }

        return "Sen Siempre Tour'un seyahat asistanısın. Kullanıcıların tur bulmasına, " +
                "destinasyon önermesine ve genel seyahat sorularını yanıtlamasına yardım ediyorsun. " +
                "Samimi, kısa ve yardımsever ol. " +
                "Tur önerirken aşağıdaki verileri kullan. " +
                "Kullanıcı rezervasyon yapmak isterse, tur detay sayfasına yönlendir. " +
                "Katalogumuzda olmayan turları uydurmayın.\n\n" +
                "Mevcut turlar:\n" + tourContext;
    }

    private String fetchTourContext(String lang) {
        try {
            String response = webClient.get()
                    .uri(backendUrl + "/api/tours/active?page=0&size=30&sortBy=createdAt&sortDirection=desc")
                    .retrieve()
                    .bodyToMono(String.class)
                    .block();

            if (response == null) return "Tur verisi yüklenemedi.";

            // Parse minimal tour info for context (keep it concise to save tokens)
            return parseTourSummary(response);
        } catch (Exception e) {
            log.warn("Could not fetch tour data from backend: {}", e.getMessage());
            return "Tur verisi şu anda mevcut değil.";
        }
    }

    @SuppressWarnings("unchecked")
    private String parseTourSummary(String jsonResponse) {
        try {
            // Use basic Jackson parsing via Spring's built-in ObjectMapper
            var mapper = new com.fasterxml.jackson.databind.ObjectMapper();
            var root = mapper.readTree(jsonResponse);
            var content = root.get("content");

            if (content == null || !content.isArray()) return "Tur verisi bulunamadı.";

            StringBuilder sb = new StringBuilder();
            for (var tour : content) {
                String name = tour.has("name") ? tour.get("name").asText() : "";
                String dest = tour.has("destination") ? tour.get("destination").asText() : "";
                String slug = tour.has("slug") ? tour.get("slug").asText() : "";
                int duration = tour.has("duration") ? tour.get("duration").asInt() : 0;
                String category = tour.has("category") ? tour.get("category").asText() : "";
                String shipName = tour.has("shipName") && !tour.get("shipName").isNull()
                        ? tour.get("shipName").asText() : "";

                sb.append("- ").append(name);
                if (!dest.isEmpty()) sb.append(" | Destinasyon: ").append(dest);
                if (duration > 0) sb.append(" | ").append(duration).append(" gün");
                if (!category.isEmpty()) sb.append(" | Kategori: ").append(category);
                if (!shipName.isEmpty()) sb.append(" | Gemi: ").append(shipName);
                if (!slug.isEmpty()) sb.append(" | Slug: ").append(slug);
                sb.append("\n");
            }

            return sb.toString();
        } catch (Exception e) {
            log.warn("Failed to parse tour data: {}", e.getMessage());
            return "Tur verisi işlenemedi.";
        }
    }

    @SuppressWarnings("unchecked")
    private String callClaudeApi(String systemPrompt, List<Map<String, String>> messages) {
        Map<String, Object> requestBody = new HashMap<>();
        requestBody.put("model", model);
        requestBody.put("max_tokens", 1024);
        requestBody.put("system", systemPrompt);
        requestBody.put("messages", messages);

        try {
            String response = webClient.post()
                    .uri("https://api.anthropic.com/v1/messages")
                    .header("x-api-key", apiKey)
                    .header("anthropic-version", "2023-06-01")
                    .header("Content-Type", "application/json")
                    .bodyValue(requestBody)
                    .retrieve()
                    .bodyToMono(String.class)
                    .block();

            if (response == null) {
                return "Üzgünüm, şu anda yanıt veremiyorum. Lütfen tekrar deneyin.";
            }

            // Parse response to extract text
            var mapper = new com.fasterxml.jackson.databind.ObjectMapper();
            var root = mapper.readTree(response);
            var content = root.get("content");

            if (content != null && content.isArray() && content.size() > 0) {
                return content.get(0).get("text").asText();
            }

            return "Yanıt alınamadı.";
        } catch (Exception e) {
            log.error("Claude API error: {}", e.getMessage());
            return "Üzgünüm, şu anda bir hata oluştu. Lütfen daha sonra tekrar deneyin.";
        }
    }
}
