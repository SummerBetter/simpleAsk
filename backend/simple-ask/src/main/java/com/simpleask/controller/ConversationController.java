package com.simpleask.controller;

import com.simpleask.entity.Conversation;
import com.simpleask.entity.Message;
import com.simpleask.repository.ConversationRepository;
import com.simpleask.repository.MessageRepository;
import org.springframework.http.HttpStatus;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.server.ResponseStatusException;

import java.util.List;
import java.util.Map;

@RestController
@RequestMapping("/api/conversations")
public class ConversationController {

    private final ConversationRepository conversationRepo;
    private final MessageRepository messageRepo;

    public ConversationController(ConversationRepository conversationRepo, MessageRepository messageRepo) {
        this.conversationRepo = conversationRepo;
        this.messageRepo = messageRepo;
    }

    @GetMapping
    public List<Conversation> list() {
        return conversationRepo.findAll();
    }

    @PostMapping
    public Conversation create() {
        return conversationRepo.save(new Conversation());
    }

    @GetMapping("/{id}")
    public Map<String, Object> detail(@PathVariable Long id) {
        Conversation conv = conversationRepo.findById(id)
            .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "会话不存在"));
        List<Message> messages = messageRepo.findByConversationIdOrderByCreatedAtAsc(id);
        return Map.of("conversation", conv, "messages", messages);
    }

    @DeleteMapping("/{id}")
    @Transactional
    public Map<String, String> delete(@PathVariable Long id) {
        if (!conversationRepo.existsById(id)) {
            throw new ResponseStatusException(HttpStatus.NOT_FOUND, "会话不存在");
        }
        messageRepo.deleteByConversationId(id);
        conversationRepo.deleteById(id);
        return Map.of("ok", "true");
    }
}
