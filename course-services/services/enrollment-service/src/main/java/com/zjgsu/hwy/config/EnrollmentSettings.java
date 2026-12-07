package com.zjgsu.hwy.config;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.cloud.context.config.annotation.RefreshScope;
import org.springframework.stereotype.Component;

@RefreshScope
@Component
public class EnrollmentSettings {

    @Value("${coursehub.enrollment.warning-threshold:0.8}")
    private double warningThreshold;

    public double warningThreshold() {
        return warningThreshold;
    }
}
