package com.zjgsu.hwy.repair.service;
import com.zjgsu.hwy.common.BusinessRuleException;
import com.zjgsu.hwy.common.ResourceNotFoundException;
import com.zjgsu.hwy.repair.client.ResidentClient;
import com.zjgsu.hwy.repair.config.RepairFeatureProperties;
import com.zjgsu.hwy.repair.dto.*;
import com.zjgsu.hwy.repair.messaging.RepairEventPublisher;
import com.zjgsu.hwy.repair.model.*;
import com.zjgsu.hwy.repair.repository.RepairTicketRepository;
import java.util.List;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
@Service
public class RepairTicketService {
 private final RepairTicketRepository tickets;
 private final ResidentClient residentClient;
 private final RepairFeatureProperties features;
 private final RepairEventPublisher publisher;
 public RepairTicketService(RepairTicketRepository t,ResidentClient residentClient,RepairFeatureProperties features,RepairEventPublisher publisher){
  tickets=t;this.residentClient=residentClient;this.features=features;this.publisher=publisher;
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
 @Transactional public RepairTicket create(CreateRepairTicketRequest r){
  checkResidentExists(r.residentId());
  checkOpenTicketQuota(r.residentId());
  RepairTicket saved=tickets.save(new RepairTicket(r.title().trim(),r.description().trim(),r.location().trim(),r.residentId()));
  // 工单落库后发布领域事件，notice-service 异步生成通知，不阻塞创建请求
  publisher.publishTicketCreated(saved);
  return saved;
 }
 @Transactional(readOnly=true) public List<RepairTicket> list(RepairStatus status,Long residentId,String keyword){
  if(keyword!=null&&!keyword.isBlank())return tickets.search(keyword.trim());
  if(residentId!=null){checkResidentExists(residentId);return tickets.findByResidentIdOrderByCreatedAtDesc(residentId);}
  if(status!=null)return tickets.findByStatusOrderByCreatedAtDesc(status);
  return tickets.findAll();
 }
 @Transactional(readOnly=true) public RepairTicket get(Long id){
  return tickets.findById(id).orElseThrow(()->new ResourceNotFoundException("报修工单不存在: "+id));
 }
 @Transactional public RepairTicket updateStatus(Long id,UpdateRepairStatusRequest r){
  RepairTicket ticket=get(id); RepairStatus old=ticket.getStatus(), next=r.status();
  boolean allowed=(old==RepairStatus.OPEN&&next==RepairStatus.IN_PROGRESS)
   ||(old==RepairStatus.IN_PROGRESS&&next==RepairStatus.RESOLVED);
  if(!allowed)throw new IllegalArgumentException("非法工单状态流转："+old+" -> "+next+"；允许 OPEN -> IN_PROGRESS -> RESOLVED");
  ticket.changeStatus(next);return tickets.save(ticket);
 }
 @Transactional public RepairTicket update(Long id,UpdateRepairTicketRequest r){
  RepairTicket ticket=get(id);
  ticket.update(
   r.title()!=null?r.title().trim():ticket.getTitle(),
   r.description()!=null?r.description().trim():ticket.getDescription(),
   r.location()!=null?r.location().trim():ticket.getLocation());
  return tickets.save(ticket);
 }
 @Transactional public void delete(Long id){
  tickets.delete(get(id));
 }
}
