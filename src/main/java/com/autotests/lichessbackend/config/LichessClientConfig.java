package com.autotests.lichessbackend.config;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.http.HttpHeaders;
import org.springframework.http.client.SimpleClientHttpRequestFactory;
import org.springframework.web.client.RestClient;
import java.time.Duration;

@Configuration
public class LichessClientConfig {
    @Bean
    public RestClient lichessRestClient(RestClient.Builder builder,
            @Value("${lichess.base-url:https://lichess.org}") String baseUrl,
            @Value("${lichess.connect-timeout:5s}") Duration connectTimeout,
            @Value("${lichess.read-timeout:30s}") Duration readTimeout,
            @Value("${lichess.user-agent:lichess-stats-backend}") String userAgent) {
        var factory = new SimpleClientHttpRequestFactory();
        factory.setConnectTimeout(connectTimeout);
        factory.setReadTimeout(readTimeout);
        return builder.baseUrl(baseUrl).requestFactory(factory)
                .defaultHeader(HttpHeaders.USER_AGENT, userAgent)
                .defaultHeader(HttpHeaders.ACCEPT, "application/x-ndjson").build();
    }
}
