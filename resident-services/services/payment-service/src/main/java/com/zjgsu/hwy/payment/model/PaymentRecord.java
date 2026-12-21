package com.zjgsu.hwy.payment.model;
import jakarta.persistence.*;
import java.math.BigDecimal;
import java.time.Instant;
@Entity
@Table(name="payment_records", indexes={
 @Index(name="idx_pay_record_bill", columnList="bill_id"),
 @Index(name="idx_pay_record_resident", columnList="resident_id")})
public class PaymentRecord {
 @Id @GeneratedValue(strategy=GenerationType.IDENTITY) private Long id;
 @Column(name="bill_id",nullable=false) private Long billId;
 @Column(name="resident_id",nullable=false) private Long residentId;
 @Column(nullable=false,precision=12,scale=2) private BigDecimal amount;
 @Enumerated(EnumType.STRING) @Column(nullable=false,length=20) private PaymentMethod method;
 @Column(length=64) private String transactionNo;
 @Column(nullable=false,updatable=false) private Instant paidAt=Instant.now();
 protected PaymentRecord(){}
 public PaymentRecord(Long billId,Long residentId,BigDecimal amount,PaymentMethod method,String transactionNo){
  this.billId=billId;this.residentId=residentId;this.amount=amount;this.method=method;this.transactionNo=transactionNo;
 }
 public Long getId(){return id;} public Long getBillId(){return billId;} public Long getResidentId(){return residentId;}
 public BigDecimal getAmount(){return amount;} public PaymentMethod getMethod(){return method;}
 public String getTransactionNo(){return transactionNo;} public Instant getPaidAt(){return paidAt;}
}
