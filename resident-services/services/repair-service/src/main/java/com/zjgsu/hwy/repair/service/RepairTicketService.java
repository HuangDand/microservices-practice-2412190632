package com.zjgsu.hwy.repair.service;
import com.zjgsu.hwy.common.BusinessRuleException;
import com.zjgsu.hwy.common.CurrentUser;
import com.zjgsu.hwy.common.ForbiddenException;
import com.zjgsu.hwy.common.ResourceNotFoundException;
import com.zjgsu.hwy.common.TooManyRequestsException;
import io.github.resilience4j.ratelimiter.RateLimiter;
import com.zjgsu.hwy.repair.client.ResidentClient;
import com.zjgsu.hwy.repair.config.RepairFeatureProperties;
import com.zjgsu.hwy.repair.dto.*;
import com.zjgsu.hwy.repair.messaging.RepairEventPublisher;
import com.zjgsu.hwy.repair.model.*;
import com.zjgsu.hwy.repair.repository.RepairTicketRepository;
import java.math.BigDecimal;
import java.util.List;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
@Service
public class RepairTicketService {
 private final RepairTicketRepository tickets;
 private final ResidentClient residentClient;
 private final RepairFeatureProperties features;
 private final RepairEventPublisher publisher;
 private final RateLimiter createTicketRateLimiter;
 public RepairTicketService(RepairTicketRepository t,ResidentClient residentClient,RepairFeatureProperties features,RepairEventPublisher publisher,RateLimiter createTicketRateLimiter){
  tickets=t;this.residentClient=residentClient;this.features=features;this.publisher=publisher;
  this.createTicketRateLimiter=createTicketRateLimiter;
 }
 private void checkResidentExists(Long residentId){
  residentClient.ensureExists(residentId);
 }
 private void checkOpenTicketQuota(Long residentId){
  int limit=features.getMaxOpenTicketsPerResident();
  long open=tickets.countByResidentIdAndStatusIn(residentId,List.of(RepairStatus.OPEN,RepairStatus.IN_PROGRESS));
  if(open>=limit)throw new BusinessRuleException("该业主未完成工单已达上限 "+limit
   +"（可在 Nacos 调整 repair.feature.max-open-tickets-per-resident）");
 }
 @Transactional public RepairTicket create(CreateRepairTicketRequest r,CurrentUser user){
  Long residentId=r.residentId();
  if(user.residentOnly()){
   Long own=user.requireResidentId();
   // 居民只能为本人报修，不信任请求体里的 residentId
   if(!own.equals(residentId)) throw new ForbiddenException("只能为本人报修工单");
   residentId=own;
  }
  // 限流：每秒 5 次令牌，拿不到立即 429，避免突发流量打穿本服务与下游
  if(!createTicketRateLimiter.acquirePermission())
   throw new TooManyRequestsException("创建工单请求过于频繁（限流 5 次/秒），请 1 秒后重试");
  checkResidentExists(residentId);
  checkOpenTicketQuota(residentId);
  BigDecimal amount=r.amount()!=null?r.amount():features.getDefaultChargeAmount();
  RepairTicket saved=tickets.save(new RepairTicket(r.title().trim(),r.description().trim(),r.location().trim(),residentId,amount));
  // 工单落库后发布领域事件，notice 与 payment 分别异步生成通知和维修账单
  publisher.publishTicketCreated(saved);
  return saved;
 }
 @Transactional(readOnly=true) public List<RepairTicket> list(RepairStatus status,Long residentId,String keyword,CurrentUser user){
  if(user.residentOnly()) return tickets.findByResidentIdOrderByCreatedAtDesc(user.requireResidentId());
  if(keyword!=null&&!keyword.isBlank())return tickets.search(keyword.trim());
  if(residentId!=null){checkResidentExists(residentId);return tickets.findByResidentIdOrderByCreatedAtDesc(residentId);}
  if(status!=null)return tickets.findByStatusOrderByCreatedAtDesc(status);
  return tickets.findAll();
 }
 @Transactional(readOnly=true) public RepairTicket get(Long id,CurrentUser user){
  RepairTicket ticket=findOrThrow(id);
  if(user.residentOnly()&&!ticket.getResidentId().equals(user.requireResidentId()))
   throw new ForbiddenException("只能查看本人的报修工单");
  return ticket;
 }
 private RepairTicket findOrThrow(Long id){
  return tickets.findById(id).orElseThrow(()->new ResourceNotFoundException("报修工单不存在: "+id));
 }
 @Transactional public RepairTicket updateStatus(Long id,UpdateRepairStatusRequest r){
  RepairTicket ticket=findOrThrow(id); RepairStatus old=ticket.getStatus(), next=r.status();
  boolean allowed=(old==RepairStatus.OPEN&&next==RepairStatus.IN_PROGRESS)
   ||(old==RepairStatus.IN_PROGRESS&&next==RepairStatus.RESOLVED);
  if(!allowed)throw new IllegalArgumentException("非法工单状态流转："+old+" -> "+next+"；允许 OPEN -> IN_PROGRESS -> RESOLVED");
  ticket.changeStatus(next);return tickets.save(ticket);
 }
 @Transactional public RepairTicket update(Long id,UpdateRepairTicketRequest r){
  RepairTicket ticket=findOrThrow(id);
  ticket.update(
   r.title()!=null?r.title().trim():ticket.getTitle(),
   r.description()!=null?r.description().trim():ticket.getDescription(),
   r.location()!=null?r.location().trim():ticket.getLocation());
  return tickets.save(ticket);
 }
 @Transactional public void delete(Long id){
  tickets.delete(findOrThrow(id));
 }
}
