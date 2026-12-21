package com.zjgsu.hwy.common;
import java.util.Map;
import java.util.stream.Collectors;
import org.springframework.http.*;
import org.springframework.web.bind.MethodArgumentNotValidException;
import org.springframework.web.bind.annotation.*;
@RestControllerAdvice
public class ApiExceptionHandler {
 @ExceptionHandler(ResourceNotFoundException.class)
 public ResponseEntity<Map<String,String>> notFound(ResourceNotFoundException ex){
  return ResponseEntity.status(HttpStatus.NOT_FOUND).body(Map.of("error",ex.getMessage()));
 }
 @ExceptionHandler(ServiceUnavailableException.class)
 public ResponseEntity<Map<String,String>> unavailable(ServiceUnavailableException ex){
  return ResponseEntity.status(HttpStatus.SERVICE_UNAVAILABLE).body(Map.of("error",ex.getMessage()));
 }
 @ExceptionHandler(TooManyRequestsException.class)
 public ResponseEntity<Map<String,String>> tooManyRequests(TooManyRequestsException ex){
  // 429：告诉调用方 1 秒后重试（限流器每秒刷新令牌）
  return ResponseEntity.status(HttpStatus.TOO_MANY_REQUESTS)
   .header(HttpHeaders.RETRY_AFTER,"1")
   .body(Map.of("error",ex.getMessage()));
 }
 @ExceptionHandler(ForbiddenException.class)
 public ResponseEntity<Map<String,String>> forbidden(ForbiddenException ex){
  return ResponseEntity.status(HttpStatus.FORBIDDEN).body(Map.of("error",ex.getMessage()));
 }
 @ExceptionHandler(IllegalArgumentException.class)
 public ResponseEntity<Map<String,String>> badRequest(IllegalArgumentException ex){
  return ResponseEntity.badRequest().body(Map.of("error",ex.getMessage()));
 }
 @ExceptionHandler(BusinessRuleException.class)
 public ResponseEntity<Map<String,String>> conflict(BusinessRuleException ex){
  return ResponseEntity.status(HttpStatus.CONFLICT).body(Map.of("error",ex.getMessage()));
 }
 @ExceptionHandler(MethodArgumentNotValidException.class)
 public ResponseEntity<Map<String,String>> validation(MethodArgumentNotValidException ex){
  String msg=ex.getBindingResult().getFieldErrors().stream()
   .map(e->e.getField()+": "+e.getDefaultMessage()).collect(Collectors.joining("; "));
  return ResponseEntity.badRequest().body(Map.of("error",msg));
 }
}
