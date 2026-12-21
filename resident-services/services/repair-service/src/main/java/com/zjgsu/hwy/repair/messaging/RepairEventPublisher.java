package com.zjgsu.hwy.repair.messaging;

import com.zjgsu.hwy.repair.config.RabbitTopologyConfig;
import com.zjgsu.hwy.repair.event.RepairTicketCreatedEvent;
import com.zjgsu.hwy.repair.model.RepairTicket;
import java.time.Instant;
import java.util.UUID;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.amqp.rabbit.core.RabbitTemplate;
import org.springframework.stereotype.Component;

/**
 * 发布报修领域事件。
 * 发送失败只记录错误日志，不阻断工单创建（消息可依据日志中的 ticketId 人工补偿）。
 */
@Component
public class RepairEventPublisher {
    private static final Logger log = LoggerFactory.getLogger(RepairEventPublisher.class);

    private final RabbitTemplate rabbit;

    public RepairEventPublisher(RabbitTemplate rabbit) {
        this.rabbit = rabbit;
    }

    public void publishTicketCreated(RepairTicket ticket) {
        RepairTicketCreatedEvent event = new RepairTicketCreatedEvent(
                UUID.randomUUID().toString(),
                ticket.getId(),
                ticket.getResidentId(),
                ticket.getTitle(),
                ticket.getLocation(),
                ticket.getAmount(),
                ticket.getStatus().name(),
                Instant.now().toString());
        try {
            // 移除 __TypeId__ 头：生产端和消费端的事件类不在同一包，
            // 让消费端按监听方法参数类型反序列化，避免跨模块类名解析失败。
            rabbit.convertAndSend(RabbitTopologyConfig.EXCHANGE, RabbitTopologyConfig.ROUTING_KEY, event,
                    message -> {
                        message.getMessageProperties().getHeaders().remove("__TypeId__");
                        return message;
                    });
            log.info("[Event] 发送工单创建事件 eventId={} ticketId={} exchange={} routingKey={}",
                    event.eventId(), event.ticketId(),
                    RabbitTopologyConfig.EXCHANGE, RabbitTopologyConfig.ROUTING_KEY);
        } catch (Exception e) {
            log.error("[Event] 工单创建事件发送失败 ticketId={}，工单已创建，可依据该 ID 人工补偿: {}",
                    ticket.getId(), e.getMessage());
        }
    }
}
