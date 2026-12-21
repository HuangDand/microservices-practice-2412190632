package com.zjgsu.hwy.payment.model;
import jakarta.persistence.*;
import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
@Entity
@Table(name="bills", indexes={
 @Index(name="idx_bill_resident", columnList="resident_id"),
 @Index(name="idx_bill_status", columnList="status")})
public class Bill {
 @Id @GeneratedValue(strategy=GenerationType.IDENTITY) private Long id;
 @Column(name="resident_id",nullable=false) private Long residentId;
 @Column(name="repair_ticket_id",unique=true) private Long repairTicketId;
 @Enumerated(EnumType.STRING) @Column(nullable=false,length=20) private BillType billType;
 @Column(nullable=false,length=120) private String title;
 @Column(nullable=false,precision=12,scale=2) private BigDecimal amount;
 @Column(nullable=false,length=20) private String period;         // 账期，如 2026-01
 @Enumerated(EnumType.STRING) @Column(nullable=false,length=20) private BillStatus status=BillStatus.UNPAID;
 @Column(nullable=false) private LocalDate dueDate;
 private Instant paidAt;
 @Column(nullable=false,updatable=false) private Instant createdAt=Instant.now();
 @Column(nullable=false) private Instant updatedAt=Instant.now();
 protected Bill(){}
 public Bill(Long residentId,BillType billType,String title,BigDecimal amount,String period,LocalDate dueDate,Long repairTicketId){
  this.residentId=residentId;this.repairTicketId=repairTicketId;this.billType=billType;this.title=title;this.amount=amount;
  this.period=period;this.dueDate=dueDate;this.status=BillStatus.UNPAID;
 }
 public void markPaid(){this.status=BillStatus.PAID;this.paidAt=Instant.now();this.updatedAt=Instant.now();}
 public Long getId(){return id;} public Long getResidentId(){return residentId;}
 public Long getRepairTicketId(){return repairTicketId;}
 public BillType getBillType(){return billType;} public String getTitle(){return title;}
 public BigDecimal getAmount(){return amount;} public String getPeriod(){return period;}
 public BillStatus getStatus(){return status;} public LocalDate getDueDate(){return dueDate;}
 public Instant getPaidAt(){return paidAt;} public Instant getCreatedAt(){return createdAt;}
 public Instant getUpdatedAt(){return updatedAt;}
}
