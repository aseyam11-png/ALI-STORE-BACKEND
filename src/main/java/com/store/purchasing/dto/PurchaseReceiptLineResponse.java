package com.store.purchasing.dto;

import lombok.Builder;
import lombok.Data;

import java.math.BigDecimal;

@Data
@Builder
public class PurchaseReceiptLineResponse {
    private Long id;
    private Long purchaseItemId;
    private Long productId;
    private String productName;
    private Integer quantity;
    private BigDecimal unitCost;
}
