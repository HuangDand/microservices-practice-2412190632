package com.zjgsu.hwy.repository;

import com.zjgsu.hwy.model.Notification;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;

public interface NotificationRepository extends JpaRepository<Notification, String> {
    boolean existsByEventId(String eventId);
    List<Notification> findByStudentIdOrderByCreatedAtDesc(String studentId);
}
