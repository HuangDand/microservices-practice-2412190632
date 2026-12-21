package com.zjgsu.hwy.payment.controller;
import com.zjgsu.hwy.common.CurrentUser;
import com.zjgsu.hwy.payment.dto.*;
import com.zjgsu.hwy.payment.model.*;
import com.zjgsu.hwy.payment.service.PaymentService;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.validation.Valid;
import java.net.URI;
import java.util.List;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;
@RestController
@RequestMapping("/api/payments")
public class PaymentController {
 private final PaymentService service;
 public PaymentController(PaymentService service){this.service=service;}
 @PostMapping("/bills") public ResponseEntity<Bill> create(@Valid @RequestBody CreateBillRequest r){
  Bill x=service.createBill(r);return ResponseEntity.created(URI.create("/api/payments/bills/"+x.getId())).body(x);
 }
 @GetMapping("/bills") public List<Bill> list(@RequestParam(required=false) BillStatus status,
  @RequestParam(required=false) Long residentId,@RequestParam(required=false) Long repairTicketId,HttpServletRequest req){
  return service.list(status,residentId,repairTicketId,CurrentUser.from(req));
 }
 @GetMapping("/bills/{id}") public Bill get(@PathVariable Long id,HttpServletRequest req){
  return service.get(id,CurrentUser.from(req));
 }
 @PostMapping("/bills/{id}/pay") public Bill pay(@PathVariable Long id,@Valid @RequestBody PayBillRequest r,HttpServletRequest req){
  return service.pay(id,r,CurrentUser.from(req));
 }
 @DeleteMapping("/bills/{id}") public ResponseEntity<Void> delete(@PathVariable Long id){
  service.delete(id);return ResponseEntity.noContent().build();
 }
 /** 业主账单汇总：未缴笔数 / 未缴金额 / 已缴笔数。 */
 @GetMapping("/summary") public BillSummary summary(@RequestParam Long residentId,HttpServletRequest req){
  return service.summary(residentId,CurrentUser.from(req));
 }
 /** 缴费流水记录。 */
 @GetMapping("/records") public List<PaymentRecord> records(HttpServletRequest req){
  return service.records(CurrentUser.from(req));
 }
}
