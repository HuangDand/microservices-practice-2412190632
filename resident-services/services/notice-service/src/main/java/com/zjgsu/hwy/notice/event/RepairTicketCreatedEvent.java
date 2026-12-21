package com.zjgsu.hwy.notice.event;

import java.math.BigDecimal;

/**
 * 报修工单创建领域事件（消费端副本）。
 * 字段必须与 repair-service 的 RepairTicketCreatedEvent 完全一致。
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
