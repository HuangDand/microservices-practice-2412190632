package com.zjgsu.hwy.payment.event;

import java.math.BigDecimal;

/** 报修工单创建领域事件（消费端副本），字段与 repair-service 保持一致。 */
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
