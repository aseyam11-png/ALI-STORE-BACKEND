package com.store.purchasing.dto;

import jakarta.validation.Valid;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.Size;
import lombok.Data;

import java.util.List;

@Data
public class PurchaseReceiptRequest {

    @Size(max = 1000)
    private String note;

    @NotEmpty
    @Valid
    private List<PurchaseReceiptLineRequest> items;
}
