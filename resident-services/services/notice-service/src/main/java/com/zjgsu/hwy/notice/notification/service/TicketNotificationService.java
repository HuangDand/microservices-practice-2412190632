package com.zjgsu.hwy.notice.notification.service;

import com.zjgsu.hwy.common.CurrentUser;
import com.zjgsu.hwy.notice.event.RepairTicketCreatedEvent;
import com.zjgsu.hwy.notice.notification.model.TicketNotification;
import com.zjgsu.hwy.notice.notification.repository.TicketNotificationRepository;
import java.util.List;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class TicketNotificationService {
    private final TicketNotificationRepository notifications;

    public TicketNotificationService(TicketNotificationRepository notifications) {
        this.notifications = notifications;
    }

    /**
     * 记录一条报修通知；相同 eventId 视为重复消息，返回 null 表示已忽略。
     */
    @Transactional
    public TicketNotification record(RepairTicketCreatedEvent event) {
        if (notifications.existsByEventId(event.eventId())) {
            return null;
        }
        String content = "您的报修工单「" + event.title() + "」已提交，当前状态 " + event.status();
        return notifications.save(new TicketNotification(
                event.eventId(), event.ticketId(), event.residentId(),
                event.title(), event.location(), content, event.status()));
    }

    @Transactional(readOnly = true)
    public List<TicketNotification> list(CurrentUser user) {
        if (user.residentOnly()) {
            return notifications.findByResidentIdOrderByReceivedAtDesc(user.requireResidentId());
        }
        return notifications.findAllByOrderByReceivedAtDesc();
    }
}
