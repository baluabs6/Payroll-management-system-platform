package com.payroll.gateway;

import java.nio.charset.StandardCharsets;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.cloud.gateway.filter.GatewayFilterChain;
import org.springframework.cloud.gateway.filter.GlobalFilter;
import org.springframework.core.Ordered;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.scheduling.annotation.EnableScheduling;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.security.core.context.ReactiveSecurityContextHolder;
import org.springframework.security.core.context.SecurityContext;
import org.springframework.stereotype.Component;
import org.springframework.web.server.ServerWebExchange;
import reactor.core.publisher.Mono;

@Component
@EnableScheduling
public class RateLimitFilter implements GlobalFilter, Ordered {

    private final SlidingWindowLimiter limiter;
    private final boolean enabled;

    public RateLimitFilter(@Value("${gateway.rate-limit.ai-per-minute:20}") int perMinute) {
        this.enabled = perMinute > 0;
        this.limiter = new SlidingWindowLimiter(Math.max(perMinute, 1), 60_000L);
    }

    @Override
    public Mono<Void> filter(ServerWebExchange exchange, GatewayFilterChain chain) {
        if (!enabled || !exchange.getRequest().getPath().value().startsWith("/api/ai/")) {
            return chain.filter(exchange);
        }
        return ReactiveSecurityContextHolder.getContext()
                .map(SecurityContext::getAuthentication)
                .map(a -> a.getName())
                .defaultIfEmpty("anonymous")
                .flatMap(user -> {
                    if (limiter.tryAcquire(user)) {
                        return chain.filter(exchange);
                    }
                    var response = exchange.getResponse();
                    response.setStatusCode(HttpStatus.TOO_MANY_REQUESTS);
                    response.getHeaders().add("Retry-After", "60");
                    response.getHeaders().setContentType(MediaType.APPLICATION_JSON);
                    byte[] body = "{\"error\":\"Too many assistant requests. Please wait a minute.\"}".getBytes(StandardCharsets.UTF_8);
                    return response.writeWith(Mono.just(response.bufferFactory().wrap(body)));
                });
    }

    @Scheduled(fixedDelay = 300_000)
    void evictIdle() {
        limiter.evictIdle();
    }

    @Override
    public int getOrder() {
        return Ordered.LOWEST_PRECEDENCE - 10;
    }
}
