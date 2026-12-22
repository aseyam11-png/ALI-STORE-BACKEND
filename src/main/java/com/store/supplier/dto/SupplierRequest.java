package com.store.supplier.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;
import lombok.Data;

@Data
public class SupplierRequest {

    @NotBlank(message = "External supplier code is required")
    @Size(max = 80)
    private String externalCode;

    @NotBlank(message = "Supplier name is required")
    @Size(max = 150)
    private String name;

    @Size(max = 30)
    private String phoneNumber;

    @Size(max = 500)
    private String physicalAddress;

    @Size(max = 100)
    private String governorate;

    @Size(max = 150)
    private String area;

    @Size(max = 1000)
    private String notes;

    private String apiBaseUrl;
    private Boolean fulfillmentEnabled;
    private Boolean inventorySyncEnabled;
}
