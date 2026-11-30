package com.zjgsu.hwy.repair.event;

/**
 * 报修工单创建领域事件。
 * 生产者：repair-service；消费者：notice-service（生成站内通知）。
 * occurredAt 使用 ISO-8601 字符串，避免跨服务反序列化时间类型时的格式差异。
 */
public record RepairTicketCreatedEvent(
        String eventId,
        Long ticketId,
        Long residentId,
        String title,
        String location,
        String status,
        String occurredAt) {
}
