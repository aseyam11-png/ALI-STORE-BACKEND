package com.store.purchasing.dto;

import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotNull;
import lombok.Data;

@Data
public class PurchaseReceiptLineRequest {

    @NotNull
    private Long purchaseItemId;

    @NotNull
    @Min(1)
    private Integer quantity;
}
