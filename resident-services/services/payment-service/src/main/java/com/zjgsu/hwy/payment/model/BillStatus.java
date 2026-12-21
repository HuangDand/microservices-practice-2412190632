package com.zjgsu.hwy.payment.model;

/** 账单状态：未缴 → 已缴（逾期仅在到期未缴时由查询/定时逻辑标记，演示以 UNPAID/PAID 为主）。 */
public enum BillStatus {
    UNPAID, PAID, OVERDUE
}
