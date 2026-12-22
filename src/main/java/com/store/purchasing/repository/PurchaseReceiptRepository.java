package com.store.purchasing.repository;

import com.store.purchasing.entity.PurchaseReceipt;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.stereotype.Repository;

import java.util.Optional;

@Repository
public interface PurchaseReceiptRepository extends JpaRepository<PurchaseReceipt, Long> {
    Optional<PurchaseReceipt> findByPurchaseIdAndIdempotencyKey(Long purchaseId, String idempotencyKey);
    long countByPurchaseId(Long purchaseId);
}
