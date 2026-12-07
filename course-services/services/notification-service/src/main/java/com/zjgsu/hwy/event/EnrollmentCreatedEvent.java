package com.zjgsu.hwy.event;

public record EnrollmentCreatedEvent(
        String eventId,
        String type,
        String studentId,
        String courseId,
        String occurredAt) {
}
