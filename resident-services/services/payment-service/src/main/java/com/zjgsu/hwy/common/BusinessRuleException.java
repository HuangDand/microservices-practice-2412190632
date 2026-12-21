package com.zjgsu.hwy.common;

/** 业务规则冲突（如账单已支付、状态不允许流转），对应 HTTP 409 Conflict。 */
public class BusinessRuleException extends RuntimeException {
    public BusinessRuleException(String message) {
        super(message);
    }
}
