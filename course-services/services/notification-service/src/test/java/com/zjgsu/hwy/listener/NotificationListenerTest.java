package com.zjgsu.hwy.listener;

import com.zjgsu.hwy.event.EnrollmentCreatedEvent;
import com.zjgsu.hwy.model.Notification;
import com.zjgsu.hwy.repository.NotificationRepository;
import com.zjgsu.hwy.service.NotificationService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

@ExtendWith(MockitoExtension.class)
class NotificationListenerTest {

    @Mock
    private NotificationRepository notificationRepository;

    private NotificationService notificationService;

    @BeforeEach
    void setUp() {
        notificationService = new NotificationService(notificationRepository);
    }

    @Test
    void 同一事件消费两次只保存一条通知() {
        EnrollmentCreatedEvent event = new EnrollmentCreatedEvent(
                "event-001", "EnrollmentCreated", "S001", "C001", "2026-11-30T14:00:00");
        when(notificationRepository.existsByEventId("event-001")).thenReturn(false, true);

        assertTrue(notificationService.handle(event), "首次消费应新增通知");
        assertFalse(notificationService.handle(event), "重复消费应被幂等跳过");

        verify(notificationRepository, times(1)).save(any(Notification.class));
    }
}
