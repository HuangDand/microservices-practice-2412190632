package com.zjgsu.hwy.payment.config;

import org.springframework.amqp.core.*;
import org.springframework.amqp.support.converter.JacksonJsonMessageConverter;
import org.springframework.amqp.support.converter.MessageConverter;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

/**
 * 缴费领域事件拓扑（生产端声明）：
 * 缴费事件：payment.events → notice.bill-paid.queue，失败消息进入对应死信队列。
 * 报修事件：repair.events → payment.repair-ticket-created.queue，用于自动生成维修账单。
 * 生产端与消费端都声明所需队列，保证对端尚未启动时消息不会丢失。
 */
@Configuration
public class RabbitTopologyConfig {
    public static final String EXCHANGE = "payment.events";
    public static final String DLX = "payment.events.dlx";
    public static final String NOTIFY_QUEUE = "notice.bill-paid.queue";
    public static final String NOTIFY_DLQ = "notice.bill-paid.dlq";
    public static final String ROUTING_KEY = "payment.bill.paid";
    public static final String DLQ_ROUTING_KEY = "payment.bill.paid.dlq";
    public static final String REPAIR_EXCHANGE = "repair.events";
    public static final String REPAIR_DLX = "repair.events.dlx";
    public static final String REPAIR_QUEUE = "payment.repair-ticket-created.queue";
    public static final String REPAIR_DLQ = "payment.repair-ticket-created.dlq";
    public static final String REPAIR_ROUTING_KEY = "repair.ticket.created";
    public static final String REPAIR_DLQ_ROUTING_KEY = "payment.repair-ticket-created.dlq";

    @Bean public TopicExchange paymentEventsExchange() {
        return ExchangeBuilder.topicExchange(EXCHANGE).durable(true).build();
    }

    @Bean public TopicExchange paymentEventsDlx() {
        return ExchangeBuilder.topicExchange(DLX).durable(true).build();
    }

    @Bean public Queue billPaidQueue() {
        return QueueBuilder.durable(NOTIFY_QUEUE)
                .deadLetterExchange(DLX)
                .deadLetterRoutingKey(DLQ_ROUTING_KEY)
                .build();
    }

    @Bean public Queue billPaidDlq() {
        return QueueBuilder.durable(NOTIFY_DLQ).build();
    }

    @Bean public Binding billPaidBinding() {
        return BindingBuilder.bind(billPaidQueue()).to(paymentEventsExchange()).with(ROUTING_KEY);
    }

    @Bean public Binding billPaidDlqBinding() {
        return BindingBuilder.bind(billPaidDlq()).to(paymentEventsDlx()).with(DLQ_ROUTING_KEY);
    }

    @Bean public TopicExchange repairEventsExchange() {
        return ExchangeBuilder.topicExchange(REPAIR_EXCHANGE).durable(true).build();
    }

    @Bean public TopicExchange repairEventsDlx() {
        return ExchangeBuilder.topicExchange(REPAIR_DLX).durable(true).build();
    }

    @Bean public Queue repairBillingQueue() {
        return QueueBuilder.durable(REPAIR_QUEUE)
                .deadLetterExchange(REPAIR_DLX)
                .deadLetterRoutingKey(REPAIR_DLQ_ROUTING_KEY)
                .build();
    }

    @Bean public Queue repairBillingDlq() {
        return QueueBuilder.durable(REPAIR_DLQ).build();
    }

    @Bean public Binding repairBillingBinding() {
        return BindingBuilder.bind(repairBillingQueue()).to(repairEventsExchange()).with(REPAIR_ROUTING_KEY);
    }

    @Bean public Binding repairBillingDlqBinding() {
        return BindingBuilder.bind(repairBillingDlq()).to(repairEventsDlx()).with(REPAIR_DLQ_ROUTING_KEY);
    }

    /** 事件以 JSON 传输，与消费端保持一致。 */
    @Bean public MessageConverter jacksonMessageConverter() {
        return new JacksonJsonMessageConverter();
    }
}
