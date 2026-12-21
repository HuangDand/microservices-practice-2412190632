package com.zjgsu.hwy.notice.event;

/**
 * 账单缴费成功领域事件（消费端副本）。
 * 字段必须与 payment-service 的 BillPaidEvent 完全一致。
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
