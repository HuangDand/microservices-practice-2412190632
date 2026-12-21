package com.zjgsu.hwy.common;

/** 触发限流（入口流量超过配额），对应 HTTP 429 Too Many Requests。 */
public class TooManyRequestsException extends RuntimeException {
    public TooManyRequestsException(String message) {
        super(message);
    }
}
