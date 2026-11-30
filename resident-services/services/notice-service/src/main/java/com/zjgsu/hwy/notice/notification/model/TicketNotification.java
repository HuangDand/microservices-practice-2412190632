package com.zjgsu.hwy.notice.notification.model;

import jakarta.persistence.*;
import java.time.Instant;

/**
 * 报修工单创建通知（消息消费的可观察结果）。
 * event_id 唯一约束用于消息幂等：同一事件重复投递只落库一次。
 */
@Entity
@Table(name = "ticket_notifications",
        uniqueConstraints = @UniqueConstraint(name = "uk_ticket_notification_event", columnNames = "event_id"))
public class TicketNotification {
    @Id @GeneratedValue(strategy = GenerationType.IDENTITY) private Long id;
    @Column(name = "event_id", nullable = false, length = 64) private String eventId;
    @Column(name = "ticket_id", nullable = false) private Long ticketId;
    @Column(name = "resident_id", nullable = false) private Long residentId;
    @Column(nullable = false, length = 120) private String title;
    @Column(nullable = false, length = 120) private String location;
    @Column(nullable = false, length = 2000) private String content;
    @Column(nullable = false, length = 20) private String status;
    @Column(nullable = false, updatable = false) private Instant receivedAt = Instant.now();

    protected TicketNotification() {}

    public TicketNotification(String eventId, Long ticketId, Long residentId,
                              String title, String location, String content, String status) {
        this.eventId = eventId;
        this.ticketId = ticketId;
        this.residentId = residentId;
        this.title = title;
        this.location = location;
        this.content = content;
        this.status = status;
    }

    public Long getId() { return id; }
    public String getEventId() { return eventId; }
    public Long getTicketId() { return ticketId; }
    public Long getResidentId() { return residentId; }
    public String getTitle() { return title; }
    public String getLocation() { return location; }
    public String getContent() { return content; }
    public String getStatus() { return status; }
    public Instant getReceivedAt() { return receivedAt; }
}
