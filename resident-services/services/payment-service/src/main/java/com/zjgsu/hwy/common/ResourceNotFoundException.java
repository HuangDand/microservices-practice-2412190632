package com.zjgsu.hwy.common;

/** 资源不存在，对应 HTTP 404 Not Found。 */
public class ResourceNotFoundException extends RuntimeException {
    public ResourceNotFoundException(String message) {
        super(message);
    }
}
