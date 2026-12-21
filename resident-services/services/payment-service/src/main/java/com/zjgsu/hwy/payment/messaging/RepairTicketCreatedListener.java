package com.zjgsu.hwy.payment.messaging;

import com.zjgsu.hwy.payment.config.RabbitTopologyConfig;
import com.zjgsu.hwy.payment.event.RepairTicketCreatedEvent;
import com.zjgsu.hwy.payment.model.Bill;
import com.zjgsu.hwy.payment.service.PaymentService;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.amqp.AmqpRejectAndDontRequeueException;
import org.springframework.amqp.rabbit.annotation.RabbitListener;
import org.springframework.stereotype.Component;

/** 消费报修创建事件，异步生成与工单一一对应的维修账单。 */
@Component
public class RepairTicketCreatedListener {
    private static final Logger log = LoggerFactory.getLogger(RepairTicketCreatedListener.class);

    private final PaymentService payments;

    public RepairTicketCreatedListener(PaymentService payments) {
        this.payments = payments;
    }

    @RabbitListener(queues = RabbitTopologyConfig.REPAIR_QUEUE)
    public void onRepairTicketCreated(RepairTicketCreatedEvent event) {
        log.info("[Billing] 收到工单创建事件 eventId={} ticketId={} residentId={}",
                event.eventId(), event.ticketId(), event.residentId());
        try {
            Bill saved = payments.createRepairBill(event.ticketId(), event.residentId(), event.title(), event.amount());
            if (saved == null) {
                log.warn("[Billing] 重复事件已忽略 eventId={} ticketId={}", event.eventId(), event.ticketId());
            } else {
                log.info("[Billing] 维修账单已生成 billId={} ticketId={} amount={}",
                        saved.getId(), event.ticketId(), saved.getAmount());
            }
        } catch (Exception e) {
            log.error("[Billing] 消费失败，消息将转入死信队列 eventId={}: {}", event.eventId(), e.getMessage(), e);
            throw new AmqpRejectAndDontRequeueException("维修账单处理失败 eventId=" + event.eventId(), e);
        }
    }
}
