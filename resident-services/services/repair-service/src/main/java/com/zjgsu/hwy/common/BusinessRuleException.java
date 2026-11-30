package com.zjgsu.hwy.common;

/** 业务规则冲突，映射为 HTTP 409。 */
public class BusinessRuleException extends RuntimeException {

    public BusinessRuleException(String message) {
        super(message);
    }
}
