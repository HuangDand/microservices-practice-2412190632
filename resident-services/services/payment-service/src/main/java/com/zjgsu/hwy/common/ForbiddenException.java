package com.zjgsu.hwy.common;

/** 403：已登录但无权访问或操作该资源。 */
public class ForbiddenException extends RuntimeException {
    public ForbiddenException(String message) {
        super(message);
    }
}
