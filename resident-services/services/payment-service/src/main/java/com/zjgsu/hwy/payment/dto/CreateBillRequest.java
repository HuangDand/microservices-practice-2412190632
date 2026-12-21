package com.zjgsu.hwy.payment.dto;
import com.zjgsu.hwy.payment.model.BillType;
import jakarta.validation.constraints.*;
import java.math.BigDecimal;
import java.time.LocalDate;
/** 生成账单请求（管理员写入）。 */
public record CreateBillRequest(
 @NotNull Long residentId,
 @NotNull BillType billType,
 @NotBlank @Size(max=120) String title,
 @NotNull @DecimalMin("0.01") BigDecimal amount,
 @NotBlank @Size(max=20) String period,
 @NotNull LocalDate dueDate) {}
