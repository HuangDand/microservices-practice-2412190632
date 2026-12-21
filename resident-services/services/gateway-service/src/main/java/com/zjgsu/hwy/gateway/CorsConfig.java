package com.zjgsu.hwy.gateway;

import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.web.cors.CorsConfiguration;
import org.springframework.web.cors.reactive.CorsWebFilter;
import org.springframework.web.cors.reactive.UrlBasedCorsConfigurationSource;

/**
 * 跨域放行：答辩用的本地静态页面（file:// 或 localhost 其它端口）需要直接调用网关。
 *
 * <p>只放行 CORS 响应头，不放行鉴权：业务接口依旧由 {@link JwtAuthFilter} 校验 Token。
 * 预检请求（OPTIONS）由 CorsWebFilter 直接应答，不会进入业务路由。
 */
@Configuration
public class CorsConfig {

    @Bean
    public CorsWebFilter corsWebFilter() {
        CorsConfiguration cfg = new CorsConfiguration();
        cfg.addAllowedOriginPattern("*");
        cfg.addAllowedHeader("*");
        cfg.addAllowedMethod("*");
        // 让浏览器端能读到多实例验证用的响应头
        cfg.addExposedHeader("X-Instance-Id");
        cfg.setMaxAge(3600L);

        UrlBasedCorsConfigurationSource source = new UrlBasedCorsConfigurationSource();
        source.registerCorsConfiguration("/**", cfg);
        return new CorsWebFilter(source);
    }
}
