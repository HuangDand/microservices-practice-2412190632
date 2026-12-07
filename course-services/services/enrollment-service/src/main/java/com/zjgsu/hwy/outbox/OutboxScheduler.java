package com.zjgsu.hwy.outbox;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

@Component
public class OutboxScheduler {

    private static final Logger log = LoggerFactory.getLogger(OutboxScheduler.class);

    private final OutboxDelivery outboxDelivery;

    public OutboxScheduler(OutboxDelivery outboxDelivery) {
        this.outboxDelivery = outboxDelivery;
    }

    @Scheduled(fixedDelayString = "${coursehub.outbox.retry-delay:5000}")
    public void poll() {
        try {
            outboxDelivery.deliverPending();
        } catch (Exception e) {
            log.warn("Outbox 投递轮询失败: {}", e.getMessage());
        }
    }
}
