package com.zjgsu.hwy.repair.dto;
import jakarta.validation.constraints.*;
import java.math.BigDecimal;
public record CreateRepairTicketRequest(
 @NotBlank @Size(max=120) String title,
 @NotBlank @Size(max=2000) String description,
 @NotBlank @Size(max=120) String location,
 @NotNull Long residentId,
 @DecimalMin("0.01") @Digits(integer=10,fraction=2) BigDecimal amount) {}
