package com.zjgsu.hwy.notice.notification.service;

import com.zjgsu.hwy.common.CurrentUser;
import com.zjgsu.hwy.notice.event.BillPaidEvent;
import com.zjgsu.hwy.notice.notification.model.PaymentNotification;
import com.zjgsu.hwy.notice.notification.repository.PaymentNotificationRepository;
import java.util.List;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class PaymentNotificationService {
    private final PaymentNotificationRepository notifications;

    public PaymentNotificationService(PaymentNotificationRepository notifications) {
        this.notifications = notifications;
    }

    /**
     * 记录一条缴费到账通知；相同 eventId 视为重复消息，返回 null 表示已忽略。
     */
    @Transactional
    public PaymentNotification record(BillPaidEvent event) {
        if (notifications.existsByEventId(event.eventId())) {
            return null;
        }
        String content = "您的账单「" + event.title() + "」已缴费 " + event.amount()
                + " 元（渠道：" + event.method() + "），到账时间 " + event.occurredAt();
        return notifications.save(new PaymentNotification(
                event.eventId(), event.billId(), event.residentId(),
                event.title(), event.amount(), event.method(), content));
    }

    @Transactional(readOnly = true)
    public List<PaymentNotification> list(CurrentUser user) {
        if (user.residentOnly()) {
            return notifications.findByResidentIdOrderByReceivedAtDesc(user.requireResidentId());
        }
        return notifications.findAllByOrderByReceivedAtDesc();
    }
}
