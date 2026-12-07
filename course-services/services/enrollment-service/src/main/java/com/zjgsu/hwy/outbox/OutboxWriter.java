package com.zjgsu.hwy.outbox;

import com.zjgsu.hwy.event.EnrollmentCreatedEvent;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;

import java.time.LocalDateTime;

@Component
public class OutboxWriter {

    private static final Logger log = LoggerFactory.getLogger(OutboxWriter.class);

    private final OutboxEventRepository outboxEventRepository;

    public OutboxWriter(OutboxEventRepository outboxEventRepository) {
        this.outboxEventRepository = outboxEventRepository;
    }

    /**
     * 在选课事务内写入 outbox 事件，与选课记录一起提交或回滚。
     */
    public void write(String studentId, String courseId) {
        EnrollmentCreatedEvent event = EnrollmentCreatedEvent.of(studentId, courseId);
        OutboxEvent outbox = new OutboxEvent();
        outbox.setEventId(event.eventId());
        outbox.setPayload(toJson(event));
        outbox.setAttempts(0);
        outbox.setCreatedAt(LocalDateTime.now());
        outboxEventRepository.save(outbox);
        log.info("Outbox 事件已写入 eventId={} studentId={} courseId={}",
                event.eventId(), studentId, courseId);
    }

    private String toJson(EnrollmentCreatedEvent event) {
        return "{\"eventId\":\"" + event.eventId()
                + "\",\"type\":\"" + event.type()
                + "\",\"studentId\":\"" + event.studentId()
                + "\",\"courseId\":\"" + event.courseId()
                + "\",\"occurredAt\":\"" + event.occurredAt() + "\"}";
    }
}
