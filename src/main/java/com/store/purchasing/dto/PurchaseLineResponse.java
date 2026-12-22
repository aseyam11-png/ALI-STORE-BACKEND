package com.store.purchasing.dto;

import lombok.Builder;
import lombok.Data;

import java.math.BigDecimal;

@Data
@Builder
public class PurchaseLineResponse {
    private Long id;
    private Long productId;
    private String productName;
    private String productSku;
    private Integer orderedQuantity;
    private Integer receivedQuantity;
    private Integer remainingQuantity;
    private BigDecimal unitCost;
    private BigDecimal lineTotal;
}
