package com.zjgsu.hwy.payment.service;
import com.zjgsu.hwy.common.BusinessRuleException;
import com.zjgsu.hwy.common.CurrentUser;
import com.zjgsu.hwy.common.ForbiddenException;
import com.zjgsu.hwy.common.ResourceNotFoundException;
import com.zjgsu.hwy.common.TooManyRequestsException;
import com.zjgsu.hwy.payment.client.ResidentClient;
import com.zjgsu.hwy.payment.dto.*;
import com.zjgsu.hwy.payment.messaging.PaymentEventPublisher;
import com.zjgsu.hwy.payment.model.*;
import com.zjgsu.hwy.payment.repository.BillRepository;
import com.zjgsu.hwy.payment.repository.PaymentRecordRepository;
import io.github.resilience4j.ratelimiter.RateLimiter;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.YearMonth;
import java.util.List;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
@Service
public class PaymentService {
 private final BillRepository bills;
 private final PaymentRecordRepository records;
 private final ResidentClient residentClient;
 private final PaymentEventPublisher publisher;
 private final RateLimiter createBillRateLimiter;
 public PaymentService(BillRepository bills,PaymentRecordRepository records,ResidentClient residentClient,
   PaymentEventPublisher publisher,RateLimiter createBillRateLimiter){
  this.bills=bills;this.records=records;this.residentClient=residentClient;this.publisher=publisher;
  this.createBillRateLimiter=createBillRateLimiter;
 }
 @Transactional public Bill createBill(CreateBillRequest r){
  // 限流：每秒 5 次令牌，拿不到立即 429，避免突发流量打穿本服务与下游
  if(!createBillRateLimiter.acquirePermission())
   throw new TooManyRequestsException("生成账单请求过于频繁（限流 5 次/秒），请 1 秒后重试");
  residentClient.ensureExists(r.residentId());
  return bills.save(new Bill(r.residentId(),r.billType(),r.title().trim(),r.amount(),r.period().trim(),r.dueDate(),null));
 }
 @Transactional public Bill createRepairBill(Long repairTicketId,Long residentId,String repairTitle,BigDecimal amount){
  if(bills.findByRepairTicketId(repairTicketId).isPresent())return null;
  String title="维修工单 #"+repairTicketId+" · "+repairTitle;
  if(title.length()>120)title=title.substring(0,120);
  return bills.save(new Bill(residentId,BillType.REPAIR,title,amount,
    YearMonth.now().toString(),LocalDate.now().plusDays(7),repairTicketId));
 }
 @Transactional(readOnly=true) public List<Bill> list(BillStatus status,Long residentId,Long repairTicketId,CurrentUser user){
  if(user.residentOnly()){
   // 居民只能看到自己的账单，忽略请求里传入的 residentId
   Long own=user.requireResidentId();
   if(repairTicketId!=null){
    Bill bill=bills.findByRepairTicketId(repairTicketId).orElse(null);
    return (bill==null||!own.equals(bill.getResidentId()))?List.of():List.of(bill);
   }
   List<Bill> mine=bills.findByResidentIdOrderByCreatedAtDesc(own);
   return status!=null?mine.stream().filter(b->b.getStatus()==status).toList():mine;
  }
  if(repairTicketId!=null){
   Bill bill=bills.findByRepairTicketId(repairTicketId).orElse(null);
   return bill==null?List.of():List.of(bill);
  }
  if(residentId!=null){residentClient.ensureExists(residentId);return bills.findByResidentIdOrderByCreatedAtDesc(residentId);}
  if(status!=null)return bills.findByStatusOrderByCreatedAtDesc(status);
  return bills.findAllByOrderByCreatedAtDesc();
 }
 @Transactional(readOnly=true) public Bill get(Long id,CurrentUser user){
  Bill bill=findOrThrow(id);
  if(user.residentOnly()&&!bill.getResidentId().equals(user.requireResidentId()))
   throw new ForbiddenException("只能查看本人的账单");
  return bill;
 }
 private Bill findOrThrow(Long id){
  return bills.findById(id).orElseThrow(()->new ResourceNotFoundException("账单不存在: "+id));
 }
 @Transactional public Bill pay(Long id,PayBillRequest r,CurrentUser user){
  Bill bill=get(id,user);
  if(bill.getStatus()!=BillStatus.UNPAID)
   throw new BusinessRuleException("账单状态不允许支付: "+bill.getStatus()+"（仅 UNPAID 可缴费）");
  bill.markPaid();
  bills.save(bill);
  PaymentRecord record=records.save(new PaymentRecord(bill.getId(),bill.getResidentId(),
    bill.getAmount(),r.method(),r.transactionNo()));
  // 缴费落库后发布领域事件，notice-service 异步生成到账通知，不阻塞缴费请求
  publisher.publishBillPaid(bill,record);
  return bill;
 }
 @Transactional public void delete(Long id){
  Bill bill=findOrThrow(id);
  if(bill.getStatus()==BillStatus.PAID)
   throw new BusinessRuleException("已支付账单不可删除（保留缴费凭证）: "+id);
  bills.delete(bill);
 }
 @Transactional(readOnly=true) public List<PaymentRecord> records(CurrentUser user){
  if(user.residentOnly()) return records.findByResidentIdOrderByPaidAtDesc(user.requireResidentId());
  return records.findAllByOrderByPaidAtDesc();
 }
 @Transactional(readOnly=true) public BillSummary summary(Long residentId,CurrentUser user){
  if(user.residentOnly()) residentId=user.requireResidentId();
  residentClient.ensureExists(residentId);
  long unpaid=bills.countByResidentIdAndStatus(residentId,BillStatus.UNPAID);
  BigDecimal unpaidTotal=bills.sumAmountByResidentIdAndStatus(residentId,BillStatus.UNPAID);
  long paid=bills.countByResidentIdAndStatus(residentId,BillStatus.PAID);
  return new BillSummary(residentId,unpaid,unpaidTotal,paid);
 }
}
