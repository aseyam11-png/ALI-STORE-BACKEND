package com.store.purchasing.dto;

import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;
import lombok.Data;

import java.time.LocalDate;
import java.util.List;

@Data
public class PurchaseCreateRequest {

    @NotNull
    private Long supplierId;

    @NotNull
    private LocalDate purchaseDate;

    @NotBlank
    @Pattern(regexp = "[A-Za-z]{3}", message = "Currency must be a three-letter ISO-style code")
    private String currency;

    @Size(max = 120)
    private String supplierInvoiceNumber;

    @Size(max = 1000)
    private String notes;

    @NotEmpty
    @Valid
    private List<PurchaseLineRequest> items;
}
