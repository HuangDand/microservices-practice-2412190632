package com.zjgsu.hwy.notice.notification.controller;

import com.zjgsu.hwy.notice.notification.model.TicketNotification;
import com.zjgsu.hwy.notice.notification.service.TicketNotificationService;
import java.util.List;
import org.springframework.web.bind.annotation.*;

/** 查询由 RabbitMQ 事件异步生成的通知，用于证明消息已被消费。 */
@RestController
@RequestMapping("/api/notifications")
public class TicketNotificationController {
    private final TicketNotificationService notifications;

    public TicketNotificationController(TicketNotificationService notifications) {
        this.notifications = notifications;
    }

    @GetMapping
    public List<TicketNotification> list() {
        return notifications.list();
    }
}
