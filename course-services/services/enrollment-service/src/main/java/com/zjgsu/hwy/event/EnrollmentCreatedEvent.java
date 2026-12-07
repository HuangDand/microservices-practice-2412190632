package com.zjgsu.hwy.event;

import java.time.LocalDateTime;
import java.util.UUID;

public record EnrollmentCreatedEvent(
        String eventId,
        String type,
        String studentId,
        String courseId,
        String occurredAt) {

    public static EnrollmentCreatedEvent of(String studentId, String courseId) {
        return new EnrollmentCreatedEvent(
                UUID.randomUUID().toString(),
                "EnrollmentCreated",
                studentId,
                courseId,
                LocalDateTime.now().withNano(0).toString());
    }
}
