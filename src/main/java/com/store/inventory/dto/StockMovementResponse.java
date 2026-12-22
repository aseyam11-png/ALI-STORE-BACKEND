package com.store.inventory.dto;

import com.store.inventory.enums.StockMovementType;
import lombok.Builder;
import lombok.Data;

import java.time.LocalDateTime;

@Data
@Builder
public class StockMovementResponse {
    private Long id;
    private Long productId;
    private StockMovementType movementType;
    private Integer quantityDelta;
    private Integer resultingBalance;
    private String sourceType;
    private Long sourceId;
    private Long sourceLineId;
    private String reason;
    private String performedBy;
    private LocalDateTime createdAt;
}
