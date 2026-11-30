package com.zjgsu.hwy.notice.notification.listener;

import com.zjgsu.hwy.notice.config.RabbitTopologyConfig;
import com.zjgsu.hwy.notice.event.RepairTicketCreatedEvent;
import com.zjgsu.hwy.notice.notification.model.TicketNotification;
import com.zjgsu.hwy.notice.notification.service.TicketNotificationService;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.amqp.AmqpRejectAndDontRequeueException;
import org.springframework.amqp.rabbit.annotation.RabbitListener;
import org.springframework.stereotype.Component;

/**
 * 消费报修工单创建事件，异步生成站内通知。
 * 处理失败抛出 AmqpRejectAndDontRequeueException：消息不重回队列，
 * 由队列的 dead-letter-exchange 转入 notice.repair-ticket-created.dlq 供人工排查。
 */
@Component
public class RepairTicketCreatedListener {
    private static final Logger log = LoggerFactory.getLogger(RepairTicketCreatedListener.class);

    private final TicketNotificationService notifications;

    public RepairTicketCreatedListener(TicketNotificationService notifications) {
        this.notifications = notifications;
    }

    @RabbitListener(queues = RabbitTopologyConfig.NOTIFY_QUEUE)
    public void onRepairTicketCreated(RepairTicketCreatedEvent event) {
        log.info("[Notify] 收到工单创建事件 eventId={} ticketId={} residentId={}",
                event.eventId(), event.ticketId(), event.residentId());
        try {
            TicketNotification saved = notifications.record(event);
            if (saved == null) {
                log.warn("[Notify] 重复事件已忽略 eventId={}", event.eventId());
            } else {
                log.info("[Notify] 通知已生成 id={} ticketId={} residentId={}",
                        saved.getId(), saved.getTicketId(), saved.getResidentId());
            }
        } catch (Exception e) {
            log.error("[Notify] 消费失败，消息将转入死信队列 eventId={}: {}",
                    event.eventId(), e.getMessage(), e);
            throw new AmqpRejectAndDontRequeueException("通知处理失败 eventId=" + event.eventId(), e);
        }
    }
}
