package com.zjgsu.hwy.common;

/** 依赖的下游服务不可用（熔断/调用失败），对应 HTTP 503 Service Unavailable。 */
public class ServiceUnavailableException extends RuntimeException {
    public ServiceUnavailableException(String message) {
        super(message);
    }
    public ServiceUnavailableException(String message, Throwable cause) {
        super(message, cause);
    }
}
