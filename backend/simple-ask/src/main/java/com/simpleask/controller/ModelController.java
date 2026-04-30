package com.simpleask.controller;

import com.simpleask.config.WebConfig;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.Map;
import java.util.List;

@RestController
@RequestMapping("/api")
public class ModelController {

    private final WebConfig config;

    public ModelController(WebConfig config) {
        this.config = config;
    }

    @GetMapping("/models")
    public Map<String, Object> getModels() {
        return Map.of("models", List.of(config.getModels()));
    }
}
