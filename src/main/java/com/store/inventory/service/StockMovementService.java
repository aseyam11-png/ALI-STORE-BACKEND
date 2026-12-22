package com.store.inventory.service;

import com.store.common.exception.ResourceNotFoundException;
import com.store.common.response.PageResponse;
import com.store.inventory.dto.StockMovementResponse;
import com.store.inventory.entity.StockMovement;
import com.store.inventory.repository.InventoryRepository;
import com.store.inventory.repository.StockMovementRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.domain.PageRequest;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
@RequiredArgsConstructor
public class StockMovementService {

    private final InventoryRepository inventoryRepository;
    private final StockMovementRepository movementRepository;

    @Transactional(readOnly = true)
    public PageResponse<StockMovementResponse> getProductMovements(Long productId, Pageable pageable) {
        if (inventoryRepository.findByProductId(productId).isEmpty()) {
            throw new ResourceNotFoundException("Inventory not found for product id: " + productId);
        }
        Pageable bounded = PageRequest.of(
                pageable.getPageNumber(), Math.min(pageable.getPageSize(), 100), pageable.getSort());
        Page<StockMovementResponse> page = movementRepository
                .findByProductIdOrderByCreatedAtDescIdDesc(productId, bounded)
                .map(this::map);
        return PageResponse.of(page.getContent(), page.getNumber(), page.getSize(),
                page.getTotalElements(), page.getTotalPages(), page.isLast());
    }

    private StockMovementResponse map(StockMovement movement) {
        return StockMovementResponse.builder()
                .id(movement.getId())
                .productId(movement.getProduct().getId())
                .movementType(movement.getMovementType())
                .quantityDelta(movement.getQuantityDelta())
                .resultingBalance(movement.getResultingBalance())
                .sourceType(movement.getSourceType())
                .sourceId(movement.getSourceId())
                .sourceLineId(movement.getSourceLineId())
                .reason(movement.getReason())
                .performedBy(movement.getPerformedBy())
                .createdAt(movement.getCreatedAt())
                .build();
    }
}
