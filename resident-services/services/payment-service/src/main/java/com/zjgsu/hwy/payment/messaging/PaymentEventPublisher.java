package com.zjgsu.hwy.payment.messaging;

import com.zjgsu.hwy.payment.config.RabbitTopologyConfig;
import com.zjgsu.hwy.payment.event.BillPaidEvent;
import com.zjgsu.hwy.payment.model.Bill;
import com.zjgsu.hwy.payment.model.PaymentRecord;
import java.time.Instant;
import java.util.UUID;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.amqp.rabbit.core.RabbitTemplate;
import org.springframework.stereotype.Component;

/**
 * 发布缴费成功领域事件。
 * 发送失败只记录错误日志，不阻断缴费落库（消息可依据日志中的 billId 人工补偿）。
 */
@Component
public class PaymentEventPublisher {
    private static final Logger log = LoggerFactory.getLogger(PaymentEventPublisher.class);

    private final RabbitTemplate rabbit;

    public PaymentEventPublisher(RabbitTemplate rabbit) {
        this.rabbit = rabbit;
    }

    public void publishBillPaid(Bill bill, PaymentRecord record) {
        BillPaidEvent event = new BillPaidEvent(
                UUID.randomUUID().toString(),
                bill.getId(),
                bill.getResidentId(),
                bill.getTitle(),
                bill.getAmount().toPlainString(),
                record.getMethod().name(),
                Instant.now().toString());
        try {
            // 移除 __TypeId__ 头：生产端和消费端的事件类不在同一包，
            // 让消费端按监听方法参数类型反序列化，避免跨模块类名解析失败。
            rabbit.convertAndSend(RabbitTopologyConfig.EXCHANGE, RabbitTopologyConfig.ROUTING_KEY, event,
                    message -> {
                        message.getMessageProperties().getHeaders().remove("__TypeId__");
                        return message;
                    });
            log.info("[Event] 发送缴费成功事件 eventId={} billId={} exchange={} routingKey={}",
                    event.eventId(), event.billId(),
                    RabbitTopologyConfig.EXCHANGE, RabbitTopologyConfig.ROUTING_KEY);
        } catch (Exception e) {
            log.error("[Event] 缴费成功事件发送失败 billId={}，缴费已完成，可依据该 ID 人工补偿: {}",
                    bill.getId(), e.getMessage());
        }
    }
}
