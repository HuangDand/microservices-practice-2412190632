package com.zjgsu.hwy.listener;

import com.zjgsu.hwy.config.RabbitTopology;
import com.zjgsu.hwy.event.EnrollmentCreatedEvent;
import com.zjgsu.hwy.service.NotificationService;
import org.springframework.amqp.rabbit.annotation.RabbitListener;
import org.springframework.stereotype.Component;

@Component
public class EnrollmentCreatedListener {

    private final NotificationService notificationService;

    public EnrollmentCreatedListener(NotificationService notificationService) {
        this.notificationService = notificationService;
    }

    @RabbitListener(queues = RabbitTopology.QUEUE)
    public void onEnrollmentCreated(EnrollmentCreatedEvent event) {
        notificationService.handle(event);
    }
}
