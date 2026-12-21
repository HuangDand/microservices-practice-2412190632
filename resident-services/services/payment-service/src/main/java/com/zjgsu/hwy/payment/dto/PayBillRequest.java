package com.zjgsu.hwy.payment.dto;
import com.zjgsu.hwy.payment.model.PaymentMethod;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
/** 账单缴费请求。 */
public record PayBillRequest(
 @NotNull PaymentMethod method,
 @Size(max=64) String transactionNo) {}
