package com.zjgsu.hwy.notice.notification.repository;

import com.zjgsu.hwy.notice.notification.model.PaymentNotification;
import java.util.List;
import org.springframework.data.jpa.repository.JpaRepository;

public interface PaymentNotificationRepository extends JpaRepository<PaymentNotification, Long> {
    boolean existsByEventId(String eventId);

    List<PaymentNotification> findAllByOrderByReceivedAtDesc();

    List<PaymentNotification> findByResidentIdOrderByReceivedAtDesc(Long residentId);
}
