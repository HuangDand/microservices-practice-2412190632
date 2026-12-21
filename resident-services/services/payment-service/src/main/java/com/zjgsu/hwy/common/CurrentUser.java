package com.zjgsu.hwy.common;

import jakarta.servlet.http.HttpServletRequest;
import java.util.Arrays;

/**
 * 当前调用方身份：解析网关注入的 X-Username / X-Roles / X-Resident-Id。
 * 没有网关头时（服务间 Feign 直连）视为内部调用，可访问全局数据。
 */
public record CurrentUser(boolean internal, boolean admin, Long residentId) {

    public static CurrentUser from(HttpServletRequest req) {
        String username = req.getHeader("X-Username");
        if (username == null || username.isBlank()) {
            return new CurrentUser(true, true, null);
        }
        String roles = req.getHeader("X-Roles");
        boolean admin = roles != null && Arrays.stream(roles.split(","))
                .map(String::trim).anyMatch("ROLE_ADMIN"::equals);
        Long residentId = null;
        String raw = req.getHeader("X-Resident-Id");
        if (raw != null && !raw.isBlank()) {
            try {
                residentId = Long.valueOf(raw.trim());
            } catch (NumberFormatException ignored) {
                // 非法头值按未绑定处理，后续访问个人数据会被 403 拒绝
            }
        }
        return new CurrentUser(false, admin, residentId);
    }

    /** 是否为普通居民账号（非管理员、非内部调用）。 */
    public boolean residentOnly() {
        return !internal && !admin;
    }

    /** 获取当前居民绑定的业主 ID；未绑定则 403。 */
    public Long requireResidentId() {
        if (residentId == null) {
            throw new ForbiddenException("当前账号未绑定业主档案，无法访问个人数据");
        }
        return residentId;
    }
}
