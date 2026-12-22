package com.store.purchasing.dto;

import com.store.purchasing.entity.PurchaseStatus;
import lombok.Builder;
import lombok.Data;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.List;

@Data
@Builder
public class PurchaseResponse {
    private Long id;
    private Long supplierId;
    private String supplierName;
    private LocalDate purchaseDate;
    private String supplierInvoiceNumber;
    private String currency;
    private PurchaseStatus status;
    private String notes;
    private String idempotencyKey;
    private BigDecimal totalAmount;
    private Integer orderedUnits;
    private Integer receivedUnits;
    private LocalDateTime createdAt;
    private List<PurchaseLineResponse> items;
}
