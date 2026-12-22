package com.store.purchasing.dto;

import lombok.Builder;
import lombok.Data;

import java.time.LocalDateTime;
import java.util.List;

@Data
@Builder
public class PurchaseReceiptResponse {
    private Long id;
    private Long purchaseId;
    private LocalDateTime receivedAt;
    private String idempotencyKey;
    private String note;
    private String receivedBy;
    private List<PurchaseReceiptLineResponse> items;
}
