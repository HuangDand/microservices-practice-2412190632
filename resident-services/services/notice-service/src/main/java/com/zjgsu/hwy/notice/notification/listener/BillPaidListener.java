package com.zjgsu.hwy.notice.notification.listener;

import com.zjgsu.hwy.notice.config.RabbitTopologyConfig;
import com.zjgsu.hwy.notice.event.BillPaidEvent;
import com.zjgsu.hwy.notice.notification.model.PaymentNotification;
import com.zjgsu.hwy.notice.notification.service.PaymentNotificationService;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.amqp.AmqpRejectAndDontRequeueException;
import org.springframework.amqp.rabbit.annotation.RabbitListener;
import org.springframework.stereotype.Component;

/**
 * 消费账单缴费成功事件，异步生成到账通知。
 * 处理失败抛出 AmqpRejectAndDontRequeueException：消息不重回队列，
 * 由队列的 dead-letter-exchange 转入 notice.bill-paid.dlq 供人工排查。
 */
@Component
public class BillPaidListener {
    private static final Logger log = LoggerFactory.getLogger(BillPaidListener.class);

    private final PaymentNotificationService notifications;

    public BillPaidListener(PaymentNotificationService notifications) {
        this.notifications = notifications;
    }

    @RabbitListener(queues = RabbitTopologyConfig.PAYMENT_NOTIFY_QUEUE)
    public void onBillPaid(BillPaidEvent event) {
        log.info("[Notify] 收到缴费成功事件 eventId={} billId={} residentId={}",
                event.eventId(), event.billId(), event.residentId());
        try {
            PaymentNotification saved = notifications.record(event);
            if (saved == null) {
                log.warn("[Notify] 重复事件已忽略 eventId={}", event.eventId());
            } else {
                log.info("[Notify] 缴费通知已生成 id={} billId={} residentId={}",
                        saved.getId(), saved.getBillId(), saved.getResidentId());
            }
        } catch (Exception e) {
            log.error("[Notify] 消费失败，消息将转入死信队列 eventId={}: {}",
                    event.eventId(), e.getMessage(), e);
            throw new AmqpRejectAndDontRequeueException("缴费通知处理失败 eventId=" + event.eventId(), e);
        }
    }
}
