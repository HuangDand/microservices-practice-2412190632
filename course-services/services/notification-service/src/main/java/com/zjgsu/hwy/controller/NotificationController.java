package com.zjgsu.hwy.controller;

import com.zjgsu.hwy.model.Notification;
import com.zjgsu.hwy.service.NotificationService;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

@RestController
@RequestMapping("/api/notifications")
public class NotificationController {

    private final NotificationService notificationService;

    public NotificationController(NotificationService notificationService) {
        this.notificationService = notificationService;
    }

    @GetMapping("/student/{studentId}")
    public List<Notification> getStudentNotifications(@PathVariable String studentId) {
        return notificationService.findByStudentId(studentId);
    }
}
