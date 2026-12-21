package com.zjgsu.hwy.payment.repository;
import com.zjgsu.hwy.payment.model.PaymentRecord;
import java.util.List;
import org.springframework.data.jpa.repository.JpaRepository;
public interface PaymentRecordRepository extends JpaRepository<PaymentRecord,Long> {
 List<PaymentRecord> findAllByOrderByPaidAtDesc();
 List<PaymentRecord> findByResidentIdOrderByPaidAtDesc(Long residentId);
}
