package com.zjgsu.hwy.repair.controller;
import com.zjgsu.hwy.common.CurrentUser;
import com.zjgsu.hwy.repair.config.RepairFeatureProperties;
import com.zjgsu.hwy.repair.dto.*;
import com.zjgsu.hwy.repair.model.*;
import com.zjgsu.hwy.repair.service.RepairTicketService;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.validation.Valid;
import java.net.URI;
import java.util.List;
import java.util.Map;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;
@RestController
@RequestMapping("/api/repair-tickets")
public class RepairTicketController {
 private final RepairTicketService service;
 private final RepairFeatureProperties features;
 public RepairTicketController(RepairTicketService service,RepairFeatureProperties features){
  this.service=service;this.features=features;
 }
 @PostMapping public ResponseEntity<RepairTicket> create(@Valid @RequestBody CreateRepairTicketRequest r,HttpServletRequest req){
  RepairTicket x=service.create(r,CurrentUser.from(req));return ResponseEntity.created(URI.create("/api/repair-tickets/"+x.getId())).body(x);
 }
 @GetMapping public List<RepairTicket> list(@RequestParam(required=false) RepairStatus status,
  @RequestParam(required=false) Long residentId,
  @RequestParam(required=false) String keyword,HttpServletRequest req){
  return service.list(status,residentId,keyword,CurrentUser.from(req));
 }
 /** 供动态配置验证脚本读取当前生效的业务参数（Nacos 变更后无需重启即可反映） */
 @GetMapping("/config/feature") public Map<String,Integer> featureConfig(){
  return Map.of("maxOpenTicketsPerResident",features.getMaxOpenTicketsPerResident());
 }
 @GetMapping("/{id}") public RepairTicket get(@PathVariable Long id,HttpServletRequest req){
  return service.get(id,CurrentUser.from(req));
 }
 @PatchMapping("/{id}/status") public RepairTicket updateStatus(@PathVariable Long id,@Valid @RequestBody UpdateRepairStatusRequest r){
  return service.updateStatus(id,r);
 }
 @PatchMapping("/{id}") public RepairTicket update(@PathVariable Long id,@Valid @RequestBody UpdateRepairTicketRequest r){
  return service.update(id,r);
 }
 @DeleteMapping("/{id}") public ResponseEntity<Void> delete(@PathVariable Long id){
  service.delete(id);return ResponseEntity.noContent().build();
 }
}
