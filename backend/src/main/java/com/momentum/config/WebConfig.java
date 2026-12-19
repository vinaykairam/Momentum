package com.momentum.config;

import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.boot.web.servlet.FilterRegistrationBean;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.core.Ordered;
import org.springframework.web.cors.CorsConfiguration;
import org.springframework.web.cors.CorsUtils;
import org.springframework.web.cors.DefaultCorsProcessor;
import org.springframework.web.cors.UrlBasedCorsConfigurationSource;
import org.springframework.web.filter.CorsFilter;

import java.io.IOException;
import java.util.List;

@Configuration
public class WebConfig {

    /**
     * CORS for the configured origins, run before the sign-in filter.
     *
     * <p>A request from any other origin is answered without CORS headers instead of being
     * rejected (only preflights are refused). Browsers send an Origin header even for same-site
     * requests, e.g. module scripts and POSTs from http://192.168.x.x:8080, and behind nginx the
     * backend can't tell those are same-site. Spring's default would answer 403 to all of them.
     */
    @Bean
    public FilterRegistrationBean<CorsFilter> corsFilter(AppSettings settings) {
        CorsConfiguration config = new CorsConfiguration();
        config.setAllowedOrigins(settings.corsOrigins());
        config.setAllowCredentials(true);
        config.setAllowedMethods(List.of("*"));
        config.setAllowedHeaders(List.of("*"));
        UrlBasedCorsConfigurationSource source = new UrlBasedCorsConfigurationSource();
        source.registerCorsConfiguration("/**", config);

        CorsFilter filter = new CorsFilter(source);
        filter.setCorsProcessor(new DefaultCorsProcessor() {
            @Override
            public boolean processRequest(CorsConfiguration cors, HttpServletRequest request, HttpServletResponse response)
                    throws IOException {
                if (cors != null && !CorsUtils.isPreFlightRequest(request)
                        && cors.checkOrigin(request.getHeader("Origin")) == null) {
                    return true;
                }
                return super.processRequest(cors, request, response);
            }
        });
        FilterRegistrationBean<CorsFilter> registration = new FilterRegistrationBean<>(filter);
        registration.setOrder(Ordered.HIGHEST_PRECEDENCE);
        return registration;
    }
}
