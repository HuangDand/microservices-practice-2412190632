package com.zjgsu.hwy.repair.event;

import java.math.BigDecimal;

/**
 * 报修工单创建领域事件。
 * 生产者：repair-service；消费者：notice-service（站内通知）、payment-service（维修账单）。
 * occurredAt 使用 ISO-8601 字符串，避免跨服务反序列化时间类型时的格式差异。
 */
public record RepairTicketCreatedEvent(
        String eventId,
        Long ticketId,
        Long residentId,
        String title,
        String location,
        BigDecimal amount,
        String status,
        String occurredAt) {
}
