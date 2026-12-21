package com.zjgsu.hwy.payment.event;

/**
 * 账单缴费成功领域事件。
 * 生产者：payment-service；消费者：notice-service（生成缴费到账通知）。
 * occurredAt 使用 ISO-8601 字符串，避免跨服务反序列化时间类型时的格式差异。
 */
public record BillPaidEvent(
        String eventId,
        Long billId,
        Long residentId,
        String title,
        String amount,
        String method,
        String occurredAt) {
}
