package com.store.purchasing.controller;

import com.store.common.response.ApiResponse;
import com.store.common.response.PageResponse;
import com.store.purchasing.dto.*;
import com.store.purchasing.service.PurchaseService;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.data.domain.Pageable;
import org.springframework.data.web.PageableDefault;
import org.springframework.data.domain.Sort;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/api/v1/admin/purchases")
@RequiredArgsConstructor
@PreAuthorize("hasRole('ADMIN')")
public class AdminPurchaseController {

    private final PurchaseService purchaseService;

    @PostMapping
    public ResponseEntity<ApiResponse<PurchaseResponse>> create(
            @Valid @RequestBody PurchaseCreateRequest request,
            @RequestHeader(name = "Idempotency-Key", required = false) String idempotencyKey) {
        return ResponseEntity.status(HttpStatus.CREATED)
                .body(ApiResponse.success(
                        purchaseService.createPurchase(request, idempotencyKey),
                        "Purchase recorded successfully"));
    }

    @GetMapping
    public ResponseEntity<ApiResponse<PageResponse<PurchaseResponse>>> getAll(
            @PageableDefault(size = 25, sort = "purchaseDate", direction = Sort.Direction.DESC)
            Pageable pageable) {
        return ResponseEntity.ok(ApiResponse.success(
                purchaseService.getPurchases(pageable), "Purchases retrieved successfully"));
    }

    @GetMapping("/{purchaseId}")
    public ResponseEntity<ApiResponse<PurchaseResponse>> getOne(@PathVariable Long purchaseId) {
        return ResponseEntity.ok(ApiResponse.success(
                purchaseService.getPurchase(purchaseId), "Purchase retrieved successfully"));
    }

    @PostMapping("/{purchaseId}/receipts")
    public ResponseEntity<ApiResponse<PurchaseReceiptResponse>> receive(
            @PathVariable Long purchaseId,
            @Valid @RequestBody PurchaseReceiptRequest request,
            @RequestHeader(name = "Idempotency-Key", required = false) String idempotencyKey) {
        return ResponseEntity.status(HttpStatus.CREATED)
                .body(ApiResponse.success(
                        purchaseService.receiveGoods(purchaseId, request, idempotencyKey),
                        "Goods receipt recorded successfully"));
    }
}
