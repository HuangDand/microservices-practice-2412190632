package com.zjgsu.hwy.repair.config;

import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.cloud.context.config.annotation.RefreshScope;
import org.springframework.stereotype.Component;

import java.math.BigDecimal;

/**
 * 报修业务参数，来源为 Nacos 的 repair.feature.*。
 * @RefreshScope 保证 Nacos 配置变更后无需重启即可生效。
 */
@Component
@RefreshScope
@ConfigurationProperties(prefix = "repair.feature")
public class RepairFeatureProperties {

    private int maxOpenTicketsPerResident = 3;
    private BigDecimal defaultChargeAmount = new BigDecimal("50.00");

    public int getMaxOpenTicketsPerResident() {
        return maxOpenTicketsPerResident;
    }

    public void setMaxOpenTicketsPerResident(int maxOpenTicketsPerResident) {
        this.maxOpenTicketsPerResident = maxOpenTicketsPerResident;
    }

    public BigDecimal getDefaultChargeAmount() {
        return defaultChargeAmount;
    }

    public void setDefaultChargeAmount(BigDecimal defaultChargeAmount) {
        this.defaultChargeAmount = defaultChargeAmount;
    }
}
