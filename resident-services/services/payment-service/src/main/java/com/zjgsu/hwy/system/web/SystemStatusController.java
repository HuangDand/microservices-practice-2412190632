package com.zjgsu.hwy.system.web;

import java.lang.management.ManagementFactory;
import java.net.InetAddress;
import java.util.Map;
import org.springframework.web.bind.annotation.*;

/**
 * 系统状态 + 实例自标识。
 * /api/system/status 返回当前实例的 hostname 和 PID，与其它服务保持一致。
 */
@RestController
@RequestMapping("/api/system")
public class SystemStatusController {

    private final String instanceId = initInstanceId();

    private static String initInstanceId() {
        try {
            String host = InetAddress.getLocalHost().getHostName();
            String pid  = ManagementFactory.getRuntimeMXBean().getName().split("@")[0];
            return host + "#" + pid;
        } catch (Exception e) {
            return "unknown#0";
        }
    }

    /** 应用健康元数据。 */
    @GetMapping("/status")
    public Map<String, String> status() {
        return Map.of(
                "application", "payment-service",
                "status", "UP",
                "instanceId", instanceId,
                "version", "0.0.1-SNAPSHOT");
    }
}
