package com.zjgsu.hwy.payment.dto;
import java.math.BigDecimal;
/** 业主账单汇总：未缴笔数 / 未缴金额 / 已缴笔数。 */
public record BillSummary(
 Long residentId,
 long unpaidCount,
 BigDecimal unpaidTotal,
 long paidCount) {}
