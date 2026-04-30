package com.simpleask.config;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Configuration;
import org.springframework.web.servlet.config.annotation.CorsRegistry;
import org.springframework.web.servlet.config.annotation.WebMvcConfigurer;

import java.util.Arrays;
import java.util.Set;
import java.util.stream.Collectors;

@Configuration
public class WebConfig implements WebMvcConfigurer {

    @Value("${ai.gateway.url}")
    private String gatewayUrl;

    @Value("${ai.gateway.key}")
    private String gatewayKey;

    @Value("${ai.models}")
    private String models;

    public String getGatewayUrl() { return gatewayUrl; }
    public String getGatewayKey() { return gatewayKey; }
    public String[] getModels() { return models.split(","); }

    public boolean isValidModel(String model) {
        return model != null && Arrays.asList(getModels()).contains(model);
    }

    @Override
    public void addCorsMappings(CorsRegistry registry) {
        registry.addMapping("/api/**")
                .allowedOrigins("http://localhost:5173")
                .allowedMethods("*");
    }
}
