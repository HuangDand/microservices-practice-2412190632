package com.zjgsu.hwy.repair.controller;

import io.github.resilience4j.circuitbreaker.CircuitBreaker;
import io.github.resilience4j.ratelimiter.RateLimiter;
import java.util.LinkedHashMap;
import java.util.Map;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * 只读的容错状态探针，专门给演示用：
 * 现场停掉 resident-service 后连续创建工单，可以看到熔断器 state 从 CLOSED → OPEN → HALF_OPEN，
 * 以及限流器剩余令牌数随请求下降。不经过网关（仅宿主机 8092 端口可访问）。
 */
@RestController
public class ResilienceProbeController {

    private final CircuitBreaker circuitBreaker;
    private final RateLimiter rateLimiter;

    public ResilienceProbeController(CircuitBreaker residentServiceCircuitBreaker,
                                     RateLimiter createTicketRateLimiter) {
        this.circuitBreaker = residentServiceCircuitBreaker;
        this.rateLimiter = createTicketRateLimiter;
    }

    @GetMapping("/internal/resilience")
    public Map<String, Object> status() {
        CircuitBreaker.Metrics cb = circuitBreaker.getMetrics();
        Map<String, Object> circuit = new LinkedHashMap<>();
        circuit.put("name", circuitBreaker.getName());
        circuit.put("state", circuitBreaker.getState().name());
        circuit.put("failureRatePercent", cb.getFailureRate());
        circuit.put("bufferedCalls", cb.getNumberOfBufferedCalls());
        circuit.put("failedCalls", cb.getNumberOfFailedCalls());
        circuit.put("notPermittedCalls", cb.getNumberOfNotPermittedCalls());

        RateLimiter.Metrics rl = rateLimiter.getMetrics();
        Map<String, Object> limiter = new LinkedHashMap<>();
        limiter.put("name", rateLimiter.getName());
        limiter.put("limitForPeriod", rateLimiter.getRateLimiterConfig().getLimitForPeriod());
        limiter.put("availablePermissions", rl.getAvailablePermissions());
        limiter.put("waitingThreads", rl.getNumberOfWaitingThreads());

        Map<String, Object> body = new LinkedHashMap<>();
        body.put("circuitBreaker", circuit);
        body.put("rateLimiter", limiter);
        return body;
    }
}
