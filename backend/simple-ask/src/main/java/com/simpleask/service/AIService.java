package com.simpleask.service;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.simpleask.config.WebConfig;
import com.simpleask.entity.Message;
import com.simpleask.repository.MessageRepository;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.io.BufferedReader;
import java.io.InputStreamReader;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Map;

@Service
public class AIService {

    private final WebConfig config;
    private final MessageRepository messageRepo;
    private final ObjectMapper mapper = new ObjectMapper();

    public AIService(WebConfig config, MessageRepository messageRepo) {
        this.config = config;
        this.messageRepo = messageRepo;
    }

    public String chatSync(Long conversationId, String userMsg, String model) {
        String response = callGateway(userMsg, model, false);
        saveMessages(conversationId, userMsg, model, response);
        return response;
    }

    @Transactional
    public void streamToText(Long conversationId, String userMsg, String model, OutputStream out) {
        String fullResponse = streamGateway(userMsg, model, out);
        saveMessages(conversationId, userMsg, model, fullResponse);
    }

    private void saveMessages(Long conversationId, String userMsg, String model, String assistantMsg) {
        Message user = new Message();
        user.setConversationId(conversationId);
        user.setRole("user");
        user.setContent(userMsg);
        messageRepo.save(user);

        Message assistant = new Message();
        assistant.setConversationId(conversationId);
        assistant.setRole("assistant");
        assistant.setModel(model);
        assistant.setContent(assistantMsg);
        messageRepo.save(assistant);
    }

    private String readErrorStream(HttpURLConnection conn) {
        try {
            StringBuilder sb = new StringBuilder();
            try (BufferedReader br = new BufferedReader(new InputStreamReader(conn.getErrorStream()))) {
                String line;
                while ((line = br.readLine()) != null) {
                    sb.append(line);
                }
            }
            return sb.toString();
        } catch (Exception e) {
            return "";
        }
    }

    private String callGateway(String userMsg, String model, boolean stream) {
        try {
            Map<String, Object> body = Map.of(
                "model", model,
                "messages", List.of(
                    Map.of("role", "user", "content", userMsg)
                ),
                "stream", stream
            );
            String json = mapper.writeValueAsString(body);

            HttpURLConnection conn = (HttpURLConnection) URI.create(config.getGatewayUrl()).toURL().openConnection();
            conn.setRequestMethod("POST");
            conn.setRequestProperty("Authorization", "Bearer " + config.getGatewayKey());
            conn.setRequestProperty("Content-Type", "application/json");
            conn.setDoOutput(true);

            try (OutputStream os = conn.getOutputStream()) {
                os.write(json.getBytes(StandardCharsets.UTF_8));
            }

            int code = conn.getResponseCode();
            if (code >= 400) {
                String errBody = readErrorStream(conn);
                throw new RuntimeException("AI 网关返回 " + code + ": " + errBody);
            }

            StringBuilder sb = new StringBuilder();
            try (BufferedReader br = new BufferedReader(new InputStreamReader(conn.getInputStream()))) {
                String line;
                while ((line = br.readLine()) != null) {
                    sb.append(line);
                }
            }

            JsonNode root = mapper.readTree(sb.toString());
            return root.path("choices").get(0).path("message").path("content").asText();
        } catch (RuntimeException e) {
            throw e;
        } catch (Exception e) {
            throw new RuntimeException("AI 网关调用失败: " + e.getMessage(), e);
        }
    }

    private String streamGateway(String userMsg, String model, OutputStream out) {
        try {
            Map<String, Object> body = Map.of(
                "model", model,
                "messages", List.of(
                    Map.of("role", "user", "content", userMsg)
                ),
                "stream", true
            );
            String json = mapper.writeValueAsString(body);

            HttpURLConnection conn = (HttpURLConnection) URI.create(config.getGatewayUrl()).toURL().openConnection();
            conn.setRequestMethod("POST");
            conn.setRequestProperty("Authorization", "Bearer " + config.getGatewayKey());
            conn.setRequestProperty("Content-Type", "application/json");
            conn.setDoOutput(true);

            try (OutputStream os = conn.getOutputStream()) {
                os.write(json.getBytes(StandardCharsets.UTF_8));
            }

            int code = conn.getResponseCode();
            if (code >= 400) {
                String errBody = readErrorStream(conn);
                throw new RuntimeException("AI 网关返回 " + code + ": " + errBody);
            }

            StringBuilder fullContent = new StringBuilder();
            try (BufferedReader br = new BufferedReader(new InputStreamReader(conn.getInputStream()))) {
                String line;
                while ((line = br.readLine()) != null) {
                    if (line.startsWith("data: ")) {
                        String data = line.substring(6);
                        if ("[DONE]".equals(data)) break;
                        try {
                            JsonNode node = mapper.readTree(data);
                            JsonNode choices = node.path("choices");
                            if (choices.size() == 0) continue;
                            JsonNode delta = choices.get(0).path("delta");
                            JsonNode contentNode = delta.path("content");
                            if (contentNode.isNull() || contentNode.asText().isEmpty()) continue;
                            String chunk = contentNode.asText();
                            fullContent.append(chunk);
                            out.write(chunk.getBytes(StandardCharsets.UTF_8));
                            out.flush();
                        } catch (Exception ignored) {}
                    }
                }
            }
            return fullContent.toString();
        } catch (RuntimeException e) {
            throw e;
        } catch (Exception e) {
            throw new RuntimeException("流式调用失败: " + e.getMessage(), e);
        }
    }

    public String autoTitle(String firstMsg) {
        if (firstMsg == null || firstMsg.isBlank()) return "新对话";
        return firstMsg.length() > 20 ? firstMsg.substring(0, 20) + "..." : firstMsg;
    }
}
