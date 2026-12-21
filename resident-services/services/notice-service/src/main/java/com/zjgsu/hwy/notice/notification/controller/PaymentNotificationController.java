package com.zjgsu.hwy.notice.notification.controller;

import com.zjgsu.hwy.common.CurrentUser;
import com.zjgsu.hwy.notice.notification.model.PaymentNotification;
import com.zjgsu.hwy.notice.notification.service.PaymentNotificationService;
import jakarta.servlet.http.HttpServletRequest;
import java.util.List;
import org.springframework.web.bind.annotation.*;

/** 查询由 RabbitMQ 缴费事件异步生成的到账通知，用于证明消息已被消费。 */
@RestController
@RequestMapping("/api/notifications/payments")
public class PaymentNotificationController {
    private final PaymentNotificationService notifications;

    public PaymentNotificationController(PaymentNotificationService notifications) {
        this.notifications = notifications;
    }

    @GetMapping
    public List<PaymentNotification> list(HttpServletRequest req) {
        return notifications.list(CurrentUser.from(req));
    }
}
