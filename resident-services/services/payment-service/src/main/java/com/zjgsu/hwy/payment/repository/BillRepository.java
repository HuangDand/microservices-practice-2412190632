package com.zjgsu.hwy.payment.repository;
import com.zjgsu.hwy.payment.model.Bill;
import com.zjgsu.hwy.payment.model.BillStatus;
import java.math.BigDecimal;
import java.util.List;
import java.util.Optional;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
public interface BillRepository extends JpaRepository<Bill,Long> {
 List<Bill> findByResidentIdOrderByCreatedAtDesc(Long residentId);
 List<Bill> findByStatusOrderByCreatedAtDesc(BillStatus status);
 List<Bill> findAllByOrderByCreatedAtDesc();
 Optional<Bill> findByRepairTicketId(Long repairTicketId);
 long countByResidentIdAndStatus(Long residentId, BillStatus status);
 @Query("select coalesce(sum(b.amount), 0) from Bill b where b.residentId = :residentId and b.status = :status")
 BigDecimal sumAmountByResidentIdAndStatus(@Param("residentId") Long residentId, @Param("status") BillStatus status);
}
