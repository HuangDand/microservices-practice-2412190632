package com.zjgsu.hwy.repair.client;

import com.zjgsu.hwy.common.ResourceNotFoundException;
import com.zjgsu.hwy.common.ServiceUnavailableException;
import feign.FeignException;
import io.github.resilience4j.circuitbreaker.CallNotPermittedException;
import io.github.resilience4j.circuitbreaker.CircuitBreaker;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;

/**
 * 业务层对业主服务的门面：由 OpenFeign + Nacos + LoadBalancer 完成服务发现与负载均衡，
 * 外层再包一层 Resilience4j 熔断器，保证下游故障不会拖垮本服务。
 *
 * <p>调用失败统一映射，保证不把依赖故障当成业务成功：
 * <ul>
 *   <li>下游 404：业主不存在，保留原有业务语义（且不计入熔断失败率）</li>
 *   <li>熔断打开：快速失败，直接 503，不再发起真实调用</li>
 *   <li>5xx / 网络异常 / 无可用实例 / 超时：统一 503，并给出清晰错误信息</li>
 * </ul>
 * 超时由 Feign 自身的读超时控制（可在 Nacos 动态调整），这里不叠加时间限制器。
 */
@Component
public class ResidentClient {
    public static final String SERVICE_ID = "resident-service";
    private static final Logger log = LoggerFactory.getLogger(ResidentClient.class);

    private final ResidentFeignClient feign;
    private final CircuitBreaker circuitBreaker;

    public ResidentClient(ResidentFeignClient feign, CircuitBreaker residentServiceCircuitBreaker) {
        this.feign = feign;
        this.circuitBreaker = residentServiceCircuitBreaker;
    }

    /** 校验业主存在；不存在抛 404，熔断打开或调用失败抛 503。 */
    public void ensureExists(Long residentId) {
        try {
            circuitBreaker.executeCallable(() -> {
                feign.exists(residentId);
                return Boolean.TRUE;
            });
        } catch (CallNotPermittedException e) {
            // 熔断已打开：快速失败，不再真实调用下游
            log.warn("业主服务熔断已打开，快速失败 residentId={}", residentId);
            throw new ServiceUnavailableException(
                    "业主服务连续失败已熔断（" + SERVICE_ID + "），10 秒后自动半开重试");
        } catch (FeignException.NotFound e) {
            // 业主不存在：404 是显式业务响应，必须保留
            throw new ResourceNotFoundException("业主不存在: " + residentId);
        } catch (FeignException e) {
            // 下游有实例但返回 5xx 等异常
            log.warn("Feign 调用业主服务失败: status={}, residentId={}", e.status(), residentId);
            throw new ServiceUnavailableException(
                    "调用业主服务失败: HTTP " + e.status() + ", residentId=" + residentId, e);
        } catch (RuntimeException e) {
            // LoadBalancer 无可用实例、连接被拒、读超时等
            log.warn("业主服务调用失败: {}", e.toString());
            throw new ServiceUnavailableException(
                    "业主服务暂时不可用（" + SERVICE_ID + "），请稍后重试", e);
        } catch (Throwable e) {
            throw new ServiceUnavailableException(
                    "业主服务调用异常（" + SERVICE_ID + "），请稍后重试", e);
        }
    }
}
