package com.zjgsu.hwy.repair.config;

import org.springframework.amqp.core.*;
import org.springframework.amqp.support.converter.JacksonJsonMessageConverter;
import org.springframework.amqp.support.converter.MessageConverter;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

/**
 * 报修领域事件拓扑（生产端声明）：
 * 主题交换机 repair.events → notice 的通知队列与 payment 的维修账单队列，
 * 两类消费失败的消息经 repair.events.dlx 分别转入各自死信队列。
 * 生产端也声明队列，保证消费者尚未启动时消息不会丢失。
 */
@Configuration
public class RabbitTopologyConfig {
    public static final String EXCHANGE = "repair.events";
    public static final String DLX = "repair.events.dlx";
    public static final String NOTIFY_QUEUE = "notice.repair-ticket-created.queue";
    public static final String NOTIFY_DLQ = "notice.repair-ticket-created.dlq";
    public static final String ROUTING_KEY = "repair.ticket.created";
    public static final String DLQ_ROUTING_KEY = "repair.ticket.created.dlq";
    public static final String PAYMENT_QUEUE = "payment.repair-ticket-created.queue";
    public static final String PAYMENT_DLQ = "payment.repair-ticket-created.dlq";
    public static final String PAYMENT_DLQ_ROUTING_KEY = "payment.repair-ticket-created.dlq";

    @Bean public TopicExchange repairEventsExchange() {
        return ExchangeBuilder.topicExchange(EXCHANGE).durable(true).build();
    }

    @Bean public TopicExchange repairEventsDlx() {
        return ExchangeBuilder.topicExchange(DLX).durable(true).build();
    }

    @Bean public Queue repairTicketCreatedQueue() {
        return QueueBuilder.durable(NOTIFY_QUEUE)
                .deadLetterExchange(DLX)
                .deadLetterRoutingKey(DLQ_ROUTING_KEY)
                .build();
    }

    @Bean public Queue repairTicketCreatedDlq() {
        return QueueBuilder.durable(NOTIFY_DLQ).build();
    }

    @Bean public Binding repairTicketCreatedBinding() {
        return BindingBuilder.bind(repairTicketCreatedQueue()).to(repairEventsExchange()).with(ROUTING_KEY);
    }

    @Bean public Binding repairTicketCreatedDlqBinding() {
        return BindingBuilder.bind(repairTicketCreatedDlq()).to(repairEventsDlx()).with(DLQ_ROUTING_KEY);
    }

    @Bean public Queue repairBillingQueue() {
        return QueueBuilder.durable(PAYMENT_QUEUE)
                .deadLetterExchange(DLX)
                .deadLetterRoutingKey(PAYMENT_DLQ_ROUTING_KEY)
                .build();
    }

    @Bean public Queue repairBillingDlq() {
        return QueueBuilder.durable(PAYMENT_DLQ).build();
    }

    @Bean public Binding repairBillingBinding() {
        return BindingBuilder.bind(repairBillingQueue()).to(repairEventsExchange()).with(ROUTING_KEY);
    }

    @Bean public Binding repairBillingDlqBinding() {
        return BindingBuilder.bind(repairBillingDlq()).to(repairEventsDlx()).with(PAYMENT_DLQ_ROUTING_KEY);
    }

    /** 事件以 JSON 传输，与消费端保持一致。 */
    @Bean public MessageConverter jacksonMessageConverter() {
        return new JacksonJsonMessageConverter();
    }
}
