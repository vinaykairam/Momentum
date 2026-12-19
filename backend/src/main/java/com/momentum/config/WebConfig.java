package com.momentum.config;

import org.springframework.context.annotation.Configuration;
import org.springframework.web.servlet.config.annotation.CorsRegistry;
import org.springframework.web.servlet.config.annotation.WebMvcConfigurer;

@Configuration
public class WebConfig implements WebMvcConfigurer {

    private final AppSettings settings;

    public WebConfig(AppSettings settings) {
        this.settings = settings;
    }

    @Override
    public void addCorsMappings(CorsRegistry registry) {
        registry.addMapping("/**")
                .allowedOrigins(settings.corsOrigins().toArray(String[]::new))
                .allowCredentials(true)
                .allowedMethods("*")
                .allowedHeaders("*");
    }
}
