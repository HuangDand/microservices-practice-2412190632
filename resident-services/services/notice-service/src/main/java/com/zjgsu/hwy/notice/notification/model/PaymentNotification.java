package com.zjgsu.hwy.notice.notification.model;

import jakarta.persistence.*;
import java.time.Instant;

/**
 * 缴费到账通知（消息消费的可观察结果）。
 * event_id 唯一约束用于消息幂等：同一事件重复投递只落库一次。
 */
@Entity
@Table(name = "payment_notifications",
        uniqueConstraints = @UniqueConstraint(name = "uk_payment_notification_event", columnNames = "event_id"))
public class PaymentNotification {
    @Id @GeneratedValue(strategy = GenerationType.IDENTITY) private Long id;
    @Column(name = "event_id", nullable = false, length = 64) private String eventId;
    @Column(name = "bill_id", nullable = false) private Long billId;
    @Column(name = "resident_id", nullable = false) private Long residentId;
    @Column(nullable = false, length = 120) private String title;
    @Column(nullable = false, length = 20) private String amount;
    @Column(nullable = false, length = 20) private String method;
    @Column(nullable = false, length = 2000) private String content;
    @Column(nullable = false, updatable = false) private Instant receivedAt = Instant.now();

    protected PaymentNotification() {}

    public PaymentNotification(String eventId, Long billId, Long residentId,
                               String title, String amount, String method, String content) {
        this.eventId = eventId;
        this.billId = billId;
        this.residentId = residentId;
        this.title = title;
        this.amount = amount;
        this.method = method;
        this.content = content;
    }

    public Long getId() { return id; }
    public String getEventId() { return eventId; }
    public Long getBillId() { return billId; }
    public Long getResidentId() { return residentId; }
    public String getTitle() { return title; }
    public String getAmount() { return amount; }
    public String getMethod() { return method; }
    public String getContent() { return content; }
    public Instant getReceivedAt() { return receivedAt; }
}
