package com.zjgsu.hwy.repair.config;

import feign.FeignException;
import io.github.resilience4j.circuitbreaker.CircuitBreaker;
import io.github.resilience4j.circuitbreaker.CircuitBreakerConfig;
import io.github.resilience4j.circuitbreaker.CircuitBreakerRegistry;
import io.github.resilience4j.micrometer.tagged.TaggedCircuitBreakerMetrics;
import io.github.resilience4j.micrometer.tagged.TaggedRateLimiterMetrics;
import io.github.resilience4j.ratelimiter.RateLimiter;
import io.github.resilience4j.ratelimiter.RateLimiterConfig;
import io.github.resilience4j.ratelimiter.RateLimiterRegistry;
import io.micrometer.core.instrument.MeterRegistry;
import java.time.Duration;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

/**
 * 容错与限流（Resilience4j 核心 API）。
 *
 * <p>熔断：Feign 调用业主服务时经过 {@link CircuitBreaker}，
 * 10 次滑动窗口内失败率 ≥50% 即打开 10 秒；打开期间直接快速失败，不再压垮下游；
 * 10 秒后进入半开，放行 3 次试探，成功则恢复。
 *
 * <p>限流：创建工单入口每秒放行 5 个请求，拿不到令牌立刻失败（HTTP 429），
 * 保护本服务与下游数据库不被突发流量打垮。
 *
 * <p>熔断器/限流器的运行状态同时绑定到 Micrometer，可在 /actuator/prometheus 中查看
 * （resilience4j_circuitbreaker_state、resilience4j_ratelimiter_available_permissions 等）。
 */
@Configuration
public class ResilienceConfig {

    /** 熔断器名字，与 {@code ResidentClient} 中取用的一致。 */
    public static final String RESIDENT_CIRCUIT_BREAKER = "residentService";
    /** 限流器名字，与 {@code RepairTicketService#create} 中取用的一致。 */
    public static final String CREATE_TICKET_LIMITER = "createTicket";

    @Bean
    public CircuitBreakerRegistry circuitBreakerRegistry(MeterRegistry meterRegistry) {
        CircuitBreakerConfig config = CircuitBreakerConfig.custom()
                .slidingWindowType(CircuitBreakerConfig.SlidingWindowType.COUNT_BASED)
                .slidingWindowSize(10)                 // 统计最近 10 次调用
                // 默认 minimumNumberOfCalls=100 大于窗口，会导致熔断永远不触发，必须显式调小
                .minimumNumberOfCalls(5)
                .failureRateThreshold(50)              // 失败率 ≥50% 打开熔断
                .waitDurationInOpenState(Duration.ofSeconds(10))
                .permittedNumberOfCallsInHalfOpenState(3)
                // 业主不存在是正常业务结果（404），不能算下游故障
                .ignoreExceptions(FeignException.NotFound.class)
                .build();
        CircuitBreakerRegistry registry = CircuitBreakerRegistry.of(config);
        // 指标上报：Grafana 里的熔断状态面板就来自这里
        TaggedCircuitBreakerMetrics.ofCircuitBreakerRegistry(registry).bindTo(meterRegistry);
        return registry;
    }

    /** 业主服务熔断器：ResidentClient 通过它调用 Feign。 */
    @Bean
    public CircuitBreaker residentServiceCircuitBreaker(CircuitBreakerRegistry registry) {
        return registry.circuitBreaker(RESIDENT_CIRCUIT_BREAKER);
    }

    @Bean
    public RateLimiterRegistry rateLimiterRegistry(MeterRegistry meterRegistry) {
        RateLimiterRegistry registry = RateLimiterRegistry.of(RateLimiterConfig.custom()
                .limitForPeriod(5)                         // 每个刷新周期放行 5 个
                .limitRefreshPeriod(Duration.ofSeconds(1))  // 1 秒刷新一次令牌
                .timeoutDuration(Duration.ZERO)             // 不排队，拿不到令牌立即拒绝
                .build());
        TaggedRateLimiterMetrics.ofRateLimiterRegistry(registry).bindTo(meterRegistry);
        return registry;
    }

    /** 创建工单入口的限流器。 */
    @Bean
    public RateLimiter createTicketRateLimiter(RateLimiterRegistry registry) {
        return registry.rateLimiter(CREATE_TICKET_LIMITER);
    }
}
