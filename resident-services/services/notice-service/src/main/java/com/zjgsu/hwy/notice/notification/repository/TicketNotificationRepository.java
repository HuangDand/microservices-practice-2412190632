package com.zjgsu.hwy.notice.notification.repository;

import com.zjgsu.hwy.notice.notification.model.TicketNotification;
import java.util.List;
import org.springframework.data.jpa.repository.JpaRepository;

public interface TicketNotificationRepository extends JpaRepository<TicketNotification, Long> {
    boolean existsByEventId(String eventId);

    List<TicketNotification> findAllByOrderByReceivedAtDesc();

    List<TicketNotification> findByResidentIdOrderByReceivedAtDesc(Long residentId);
}
