package com.zjgsu.hwy.outbox;

import com.zjgsu.hwy.config.RabbitTopology;
import jakarta.annotation.PostConstruct;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.amqp.core.Message;
import org.springframework.amqp.core.MessageProperties;
import org.springframework.amqp.rabbit.connection.CorrelationData;
import org.springframework.amqp.rabbit.core.RabbitTemplate;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

import java.nio.charset.StandardCharsets;
import java.time.LocalDateTime;
import java.util.List;
import java.util.concurrent.TimeUnit;

@Component
public class OutboxDelivery {

    private static final Logger log = LoggerFactory.getLogger(OutboxDelivery.class);

    private final OutboxEventRepository outboxEventRepository;
    private final RabbitTemplate rabbitTemplate;

    public OutboxDelivery(OutboxEventRepository outboxEventRepository, RabbitTemplate rabbitTemplate) {
        this.outboxEventRepository = outboxEventRepository;
        this.rabbitTemplate = rabbitTemplate;
    }

    @PostConstruct
    void configureTemplate() {
        rabbitTemplate.setMandatory(true);
        rabbitTemplate.setReturnsCallback(returned -> log.error(
                "消息无法路由 exchange={} routingKey={} reply={}",
                returned.getExchange(), returned.getRoutingKey(), returned.getReplyText()));
    }

    /**
     * 领取未发送事件并投递；失败只累计 attempts/last_error，等待下一轮重试。
     */
    @Transactional
    public void deliverPending() {
        List<OutboxEvent> events = outboxEventRepository.findTop20BySentAtIsNullOrderByCreatedAtAsc();
        for (OutboxEvent event : events) {
            try {
                send(event);
                event.setSentAt(LocalDateTime.now());
                event.setLastError(null);
                log.info("Outbox 事件已发送 eventId={} attempts={}", event.getEventId(), event.getAttempts());
            } catch (Exception e) {
                event.setAttempts(event.getAttempts() + 1);
                event.setLastError(truncate(e.getMessage()));
                log.warn("Outbox 发送失败 eventId={} attempts={} : {}",
                        event.getEventId(), event.getAttempts(), e.getMessage());
            }
            outboxEventRepository.save(event);
        }
    }

    private void send(OutboxEvent event) throws Exception {
        MessageProperties properties = new MessageProperties();
        properties.setContentType(MessageProperties.CONTENT_TYPE_JSON);
        Message message = new Message(event.getPayload().getBytes(StandardCharsets.UTF_8), properties);

        CorrelationData correlationData = new CorrelationData(event.getEventId());
        rabbitTemplate.send(RabbitTopology.EXCHANGE, RabbitTopology.ROUTING_KEY, message, correlationData);

        CorrelationData.Confirm confirm = correlationData.getFuture().get(5, TimeUnit.SECONDS);
        if (confirm != null && !confirm.isAck()) {
            throw new IllegalStateException("Broker 未确认: " + confirm.getReason());
        }
    }

    private String truncate(String message) {
        if (message == null) {
            return "unknown error";
        }
        return message.length() > 500 ? message.substring(0, 500) : message;
    }
}
