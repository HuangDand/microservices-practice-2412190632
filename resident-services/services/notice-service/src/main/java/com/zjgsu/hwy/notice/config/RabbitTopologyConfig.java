package com.zjgsu.hwy.notice.config;

import org.springframework.amqp.core.*;
import org.springframework.amqp.support.converter.JacksonJsonMessageConverter;
import org.springframework.amqp.support.converter.MessageConverter;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

/**
 * 报修领域事件拓扑（消费端声明，与生产端保持一致）。
 * 队列与死信参数必须完全相同，否则 RabbitMQ 会报 PRECONDITION_FAILED。
 */
@Configuration
public class RabbitTopologyConfig {
    public static final String EXCHANGE = "repair.events";
    public static final String DLX = "repair.events.dlx";
    public static final String NOTIFY_QUEUE = "notice.repair-ticket-created.queue";
    public static final String NOTIFY_DLQ = "notice.repair-ticket-created.dlq";
    public static final String ROUTING_KEY = "repair.ticket.created";
    public static final String DLQ_ROUTING_KEY = "repair.ticket.created.dlq";

    // ---------- 缴费事件拓扑（与 payment-service 生产端保持一致） ----------
    public static final String PAYMENT_EXCHANGE = "payment.events";
    public static final String PAYMENT_DLX = "payment.events.dlx";
    public static final String PAYMENT_NOTIFY_QUEUE = "notice.bill-paid.queue";
    public static final String PAYMENT_NOTIFY_DLQ = "notice.bill-paid.dlq";
    public static final String PAYMENT_ROUTING_KEY = "payment.bill.paid";
    public static final String PAYMENT_DLQ_ROUTING_KEY = "payment.bill.paid.dlq";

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

    // ---------- 缴费事件拓扑 Bean ----------
    @Bean public TopicExchange paymentEventsExchange() {
        return ExchangeBuilder.topicExchange(PAYMENT_EXCHANGE).durable(true).build();
    }

    @Bean public TopicExchange paymentEventsDlx() {
        return ExchangeBuilder.topicExchange(PAYMENT_DLX).durable(true).build();
    }

    @Bean public Queue billPaidQueue() {
        return QueueBuilder.durable(PAYMENT_NOTIFY_QUEUE)
                .deadLetterExchange(PAYMENT_DLX)
                .deadLetterRoutingKey(PAYMENT_DLQ_ROUTING_KEY)
                .build();
    }

    @Bean public Queue billPaidDlq() {
        return QueueBuilder.durable(PAYMENT_NOTIFY_DLQ).build();
    }

    @Bean public Binding billPaidBinding() {
        return BindingBuilder.bind(billPaidQueue()).to(paymentEventsExchange()).with(PAYMENT_ROUTING_KEY);
    }

    @Bean public Binding billPaidDlqBinding() {
        return BindingBuilder.bind(billPaidDlq()).to(paymentEventsDlx()).with(PAYMENT_DLQ_ROUTING_KEY);
    }

    /** 与生产端使用同一 JSON 转换器。 */
    @Bean public MessageConverter jacksonMessageConverter() {
        return new JacksonJsonMessageConverter();
    }
}
