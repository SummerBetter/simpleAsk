package com.simpleask.controller;

import com.simpleask.dto.ChatRequest;
import com.simpleask.entity.Conversation;
import com.simpleask.repository.ConversationRepository;
import com.simpleask.service.AIService;
import jakarta.validation.Valid;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.server.ResponseStatusException;
import org.springframework.web.servlet.mvc.method.annotation.StreamingResponseBody;

import java.util.Map;

@RestController
@RequestMapping("/api/chat")
public class ChatController {

    private final AIService aiService;
    private final ConversationRepository conversationRepo;

    public ChatController(AIService aiService, ConversationRepository conversationRepo) {
        this.aiService = aiService;
        this.conversationRepo = conversationRepo;
    }

    @PostMapping
    @Transactional
    public Map<String, Object> chat(@Valid @RequestBody ChatRequest req) {
        Conversation conv = conversationRepo.findById(req.getConversationId())
            .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "会话不存在"));

        conversationRepo.setTitleIfNew(conv.getId(), aiService.autoTitle(req.getMessage()));

        String response = aiService.chatSync(conv.getId(), req.getMessage(), req.getModel());
        return Map.of("content", response);
    }

    @PostMapping(value = "/stream", produces = MediaType.TEXT_PLAIN_VALUE)
    @Transactional
    public StreamingResponseBody chatStream(@Valid @RequestBody ChatRequest req) {
        Conversation conv = conversationRepo.findById(req.getConversationId())
            .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "会话不存在"));

        conversationRepo.setTitleIfNew(conv.getId(), aiService.autoTitle(req.getMessage()));

        return out -> aiService.streamToText(conv.getId(), req.getMessage(), req.getModel(), out);
    }
}
