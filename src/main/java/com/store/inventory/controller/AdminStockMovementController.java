package com.store.inventory.controller;

import com.store.common.response.ApiResponse;
import com.store.common.response.PageResponse;
import com.store.inventory.dto.StockMovementResponse;
import com.store.inventory.service.StockMovementService;
import lombok.RequiredArgsConstructor;
import org.springframework.data.domain.Pageable;
import org.springframework.data.web.PageableDefault;
import org.springframework.data.domain.Sort;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/api/v1/admin/inventory")
@RequiredArgsConstructor
@PreAuthorize("hasRole('ADMIN')")
public class AdminStockMovementController {

    private final StockMovementService stockMovementService;

    @GetMapping("/product/{productId}/movements")
    public ResponseEntity<ApiResponse<PageResponse<StockMovementResponse>>> getProductMovements(
            @PathVariable Long productId,
            @PageableDefault(size = 50, sort = "createdAt", direction = Sort.Direction.DESC)
            Pageable pageable) {
        return ResponseEntity.ok(ApiResponse.success(
                stockMovementService.getProductMovements(productId, pageable),
                "Stock movements retrieved successfully"));
    }
}
