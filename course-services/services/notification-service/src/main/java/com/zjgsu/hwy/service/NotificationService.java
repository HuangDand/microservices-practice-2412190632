package com.zjgsu.hwy.service;

import com.zjgsu.hwy.event.EnrollmentCreatedEvent;
import com.zjgsu.hwy.model.Notification;
import com.zjgsu.hwy.repository.NotificationRepository;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDateTime;
import java.util.List;
import java.util.UUID;

@Service
public class NotificationService {

    private static final Logger log = LoggerFactory.getLogger(NotificationService.class);

    private final NotificationRepository notificationRepository;

    public NotificationService(NotificationRepository notificationRepository) {
        this.notificationRepository = notificationRepository;
    }

    /**
     * 以 eventId 幂等消费：同一事件只保存一条通知，返回是否本次新增。
     */
    @Transactional
    public boolean handle(EnrollmentCreatedEvent event) {
        if (notificationRepository.existsByEventId(event.eventId())) {
            log.info("重复事件已跳过 eventId={} studentId={} courseId={}",
                    event.eventId(), event.studentId(), event.courseId());
            return false;
        }
        Notification notification = new Notification();
        notification.setId(UUID.randomUUID().toString());
        notification.setEventId(event.eventId());
        notification.setStudentId(event.studentId());
        notification.setCourseId(event.courseId());
        notification.setType(event.type());
        notification.setMessage("选课成功：学生 " + event.studentId() + " 已选修课程 " + event.courseId());
        notification.setCreatedAt(LocalDateTime.now());
        notificationRepository.save(notification);
        log.info("通知已保存 eventId={} studentId={} courseId={}",
                event.eventId(), event.studentId(), event.courseId());
        return true;
    }

    public List<Notification> findByStudentId(String studentId) {
        return notificationRepository.findByStudentIdOrderByCreatedAtDesc(studentId);
    }
}
