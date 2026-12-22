package com.store.inventory.service;

import com.store.common.exception.BusinessException;
import com.store.common.exception.ResourceNotFoundException;
import com.store.inventory.dto.InventoryResponse;
import com.store.inventory.dto.UpdateStockRequest;
import com.store.inventory.entity.Inventory;
import com.store.inventory.entity.InventoryReservation;
import com.store.inventory.entity.StockMovement;
import com.store.inventory.enums.InventoryReservationStatus;
import com.store.inventory.enums.InventorySource;
import com.store.inventory.enums.PublicAvailability;
import com.store.inventory.enums.StockMovementType;
import com.store.inventory.repository.InventoryRepository;
import com.store.inventory.repository.InventoryReservationRepository;
import com.store.inventory.repository.StockMovementRepository;
import com.store.product.entity.Product;
import com.store.order.entity.OrderItem;
import lombok.RequiredArgsConstructor;
import jakarta.persistence.EntityManager;
import jakarta.persistence.PersistenceContext;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDateTime;
import java.util.Collection;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;
import java.util.function.Function;
import java.util.stream.Collectors;

@Service
@RequiredArgsConstructor
public class InventoryService {

    @org.springframework.beans.factory.annotation.Value("${app.inventory-sync.stale-after-ms:1800000}")
    private long staleAfterMs;

    private final InventoryRepository inventoryRepository;
    private final InventoryReservationRepository reservationRepository;
    private final StockMovementRepository stockMovementRepository;

    @PersistenceContext
    private EntityManager entityManager;

    @Transactional
    public Inventory initializeForProduct(Product product) {
        return inventoryRepository.findByProductId(product.getId())
                .orElseGet(() -> inventoryRepository.save(
                        Inventory.builder().product(product).quantity(0).reservedQuantity(0)
                                .lowStockThreshold(5).source(null).lastSyncedAt(null)
                                .supplierReportedQuantity(null).inventoryDiscrepancy(false).build()));
    }

    public InventoryResponse getInventoryByProductId(Long productId) {
        Inventory inventory = inventoryRepository.findByProductId(productId)
                .orElseThrow(() -> new ResourceNotFoundException("Inventory not found for product id: " + productId));
        return mapToResponse(inventory);
    }

    public java.util.Optional<Inventory> findInventoryEntity(Long productId) {
        return inventoryRepository.findByProductId(productId);
    }

    public Map<Long, Inventory> getInventoriesByProductIds(Collection<Long> productIds) {
        if (productIds == null || productIds.isEmpty()) return Map.of();
        return inventoryRepository.findAllByProductIdIn(productIds).stream()
                .collect(Collectors.toMap(inv -> inv.getProduct().getId(), Function.identity(), (left, right) -> left));
    }

    public PublicAvailability getPublicAvailability(Inventory inventory) {
        if (inventory == null || !isKnown(inventory)) return PublicAvailability.UNKNOWN;
        return inventory.getQuantity() - inventory.getReservedQuantity() > 0
                ? PublicAvailability.IN_STOCK : PublicAvailability.OUT_OF_STOCK;
    }

    public int getAvailableQuantity(Inventory inventory) {
        if (inventory == null || !isKnown(inventory)) return 0;
        return Math.max(0, inventory.getQuantity() - inventory.getReservedQuantity());
    }

    public int getAvailableQuantity(Long productId) {
        return inventoryRepository.findByProductId(productId)
                .filter(this::isKnown)
                .map(inv -> Math.max(0, inv.getQuantity() - inv.getReservedQuantity()))
                .orElse(0);
    }

    @Transactional
    public boolean isAvailableForQuantity(Long productId, int quantity) {
        if (quantity < 1) return false;
        Inventory inventory = inventoryRepository.findByProductIdForUpdate(productId)
                .orElseThrow(() -> new ResourceNotFoundException("Inventory not found for product id: " + productId));
        return isKnown(inventory) && inventory.getQuantity() - inventory.getReservedQuantity() >= quantity;
    }

    public PublicAvailability getPublicAvailability(Long productId) {
        return inventoryRepository.findByProductId(productId)
                .map(inv -> {
                    if (!isKnown(inv)) return PublicAvailability.UNKNOWN;
                    return (inv.getQuantity() - inv.getReservedQuantity()) > 0
                            ? PublicAvailability.IN_STOCK : PublicAvailability.OUT_OF_STOCK;
                }).orElse(PublicAvailability.UNKNOWN);
    }

    @Transactional
    public void reserveStock(Long productId, int quantity, Long orderItemId) {
        if (quantity < 1) throw new BusinessException("Reservation quantity must be at least 1");
        if (orderItemId == null) throw new BusinessException("An order line is required to own a stock reservation");

        OrderItem orderItem = entityManager.find(OrderItem.class, orderItemId);
        if (orderItem == null) {
            throw new BusinessException("Cannot reserve stock for a missing order line " + orderItemId);
        }
        if (orderItem.getProduct() == null
                || !Objects.equals(orderItem.getProduct().getId(), productId)) {
            throw new BusinessException("Reservation product does not match order line " + orderItemId);
        }
        if (!Objects.equals(orderItem.getQuantity(), quantity)) {
            throw new BusinessException("Reservation quantity does not match order line " + orderItemId);
        }

        InventoryReservation existing = reservationRepository.findByOrderItemIdForUpdate(orderItemId).orElse(null);
        if (existing != null) {
            if (existing.getProduct().getId().equals(productId)
                    && existing.getQuantity() == quantity
                    && existing.getStatus() == InventoryReservationStatus.RESERVED) return;
            throw new BusinessException("An incompatible inventory reservation already exists for order line " + orderItemId);
        }

        Inventory inventory = inventoryRepository.findByProductIdForUpdate(productId)
                .orElseThrow(() -> new ResourceNotFoundException("Inventory not found for product id: " + productId));
        if (!isKnown(inventory)) throw new BusinessException("Inventory is not synchronized for product id: " + productId);

        int available = inventory.getQuantity() - inventory.getReservedQuantity();
        if (available < quantity) throw new BusinessException("Insufficient stock for product id: " + productId);

        inventory.setReservedQuantity(inventory.getReservedQuantity() + quantity);
        refreshDiscrepancy(inventory);
        inventoryRepository.save(inventory);
        reservationRepository.save(InventoryReservation.builder()
                .orderItem(orderItem)
                .product(inventory.getProduct())
                .quantity(quantity)
                .status(InventoryReservationStatus.RESERVED)
                .build());
    }

    @Transactional
    public void commitReservedStock(Long orderItemId) {
        InventoryReservation reservation = reservationRepository.findByOrderItemIdForUpdate(orderItemId)
                .orElseThrow(() -> new BusinessException("No owned inventory reservation exists for order line " + orderItemId));
        if (reservation.getStatus() == InventoryReservationStatus.COMMITTED) return;
        if (reservation.getStatus() != InventoryReservationStatus.RESERVED) {
            throw new BusinessException("Inventory reservation has already been released");
        }

        assertReservationMatchesOrderLine(reservation, orderItemId);
        Long productId = reservation.getProduct().getId();
        int quantity = reservation.getQuantity();
        Inventory inventory = inventoryRepository.findByProductIdForUpdate(productId)
                .orElseThrow(() -> new ResourceNotFoundException("Inventory not found for product id: " + productId));
        if (inventory.getReservedQuantity() < quantity || inventory.getQuantity() < quantity) {
            throw new BusinessException("Owned reserved stock cannot be committed for order line " + orderItemId);
        }

        inventory.setReservedQuantity(inventory.getReservedQuantity() - quantity);
        inventory.setQuantity(inventory.getQuantity() - quantity);
        refreshDiscrepancy(inventory);
        inventoryRepository.save(inventory);

        OrderItem orderItem = reservation.getOrderItem();
        Long orderId = orderItem.getOrder() == null ? null : orderItem.getOrder().getId();
        appendMovement(
                inventory.getProduct(), StockMovementType.SALE, -quantity, inventory.getQuantity(),
                "ORDER", orderId, orderItemId, null,
                "Stock committed for order line " + orderItemId,
                "order-item-sale:" + orderItemId, currentActor());

        reservation.setStatus(InventoryReservationStatus.COMMITTED);
        reservationRepository.save(reservation);
    }

    @Transactional
    public void releaseReservedStock(Long orderItemId) {
        InventoryReservation reservation = reservationRepository.findByOrderItemIdForUpdate(orderItemId).orElse(null);
        // Missing ownership data is intentionally not allowed to decrement the aggregate
        // counter: guessing here can release stock belonging to another order.
        if (reservation == null || reservation.getStatus() == InventoryReservationStatus.RELEASED
                || reservation.getStatus() == InventoryReservationStatus.COMMITTED) return;

        assertReservationMatchesOrderLine(reservation, orderItemId);
        Long productId = reservation.getProduct().getId();
        int quantity = reservation.getQuantity();
        Inventory inventory = inventoryRepository.findByProductIdForUpdate(productId)
                .orElseThrow(() -> new ResourceNotFoundException("Inventory not found for product id: " + productId));
        if (inventory.getReservedQuantity() < quantity) {
            throw new BusinessException("Owned inventory reservation is inconsistent for order line " + orderItemId);
        }

        inventory.setReservedQuantity(inventory.getReservedQuantity() - quantity);
        refreshDiscrepancy(inventory);
        inventoryRepository.save(inventory);
        reservation.setStatus(InventoryReservationStatus.RELEASED);
        reservationRepository.save(reservation);
    }

    private void assertReservationMatchesOrderLine(InventoryReservation reservation, Long orderItemId) {
        OrderItem orderItem = reservation.getOrderItem();
        if (orderItem == null
                || !Objects.equals(orderItem.getId(), orderItemId)
                || orderItem.getProduct() == null
                || !Objects.equals(orderItem.getProduct().getId(), reservation.getProduct().getId())
                || !Objects.equals(orderItem.getQuantity(), reservation.getQuantity())) {
            throw new BusinessException("Inventory reservation ownership does not match order line " + orderItemId);
        }
    }

    @Transactional
    public void receivePurchaseReceiptStock(
            Long productId, int quantity, Long receiptId, Long receiptItemId, String actor) {
        if (quantity < 1) throw new BusinessException("Received quantity must be at least 1");
        Inventory inventory = inventoryRepository.findByProductIdForUpdate(productId)
                .orElseThrow(() -> new ResourceNotFoundException("Inventory not found for product id: " + productId));

        int nextQuantity;
        try {
            nextQuantity = Math.addExact(inventory.getQuantity(), quantity);
        } catch (ArithmeticException ex) {
            throw new BusinessException("Received quantity exceeds the supported inventory range");
        }

        inventory.setQuantity(nextQuantity);
        inventory.setSource(InventorySource.MANUAL);
        inventory.setLastSyncedAt(LocalDateTime.now());
        inventory.setSupplierReportedQuantity(null);
        inventory.setInventoryDiscrepancy(false);
        inventoryRepository.save(inventory);

        appendMovement(
                inventory.getProduct(), StockMovementType.GOODS_RECEIVED, quantity, nextQuantity,
                "PURCHASE_RECEIPT", receiptId, receiptItemId, receiptItemId,
                "Goods received against purchase receipt #" + receiptId,
                "purchase-receipt-item:" + receiptItemId, actor);
    }

    @Transactional
    public InventoryResponse syncSupplierStock(Long productId, int quantity, LocalDateTime syncedAt) {
        if (quantity < 0) throw new BusinessException("Supplier inventory quantity cannot be negative");

        Inventory inventory = inventoryRepository.findByProductIdForUpdate(productId)
                .orElseThrow(() -> new ResourceNotFoundException("Inventory not found for product id: " + productId));

        LocalDateTime effectiveSyncTime = syncedAt != null ? syncedAt : LocalDateTime.now();

        // Supplier responses can arrive out of order. Never let an older snapshot
        // overwrite a newer one.
        if (inventory.getLastSyncedAt() != null
                && !effectiveSyncTime.isAfter(inventory.getLastSyncedAt())) {
            return mapToResponse(inventory);
        }

        if (quantity < inventory.getReservedQuantity()) {
            throw new BusinessException("Supplier quantity cannot be lower than currently reserved stock");
        }

        int delta = quantity - inventory.getQuantity();
        inventory.setQuantity(quantity);
        inventory.setSource(InventorySource.SUPPLIER_SYNC);
        inventory.setLastSyncedAt(effectiveSyncTime);
        inventory.setSupplierReportedQuantity(quantity);
        refreshDiscrepancy(inventory);
        Inventory saved = inventoryRepository.save(inventory);

        if (delta != 0) {
            appendMovement(
                    inventory.getProduct(), StockMovementType.SUPPLIER_SYNC_ADJUSTMENT, delta, quantity,
                    "SUPPLIER_SNAPSHOT", null, null, null,
                    "Supplier inventory snapshot applied at " + effectiveSyncTime,
                    "supplier-snapshot:" + productId + ":" + effectiveSyncTime, "SYSTEM");
        }
        return mapToResponse(saved);
    }

    @Transactional
    public InventoryResponse updateStock(Long productId, UpdateStockRequest request) {
        Inventory inventory = inventoryRepository.findByProductIdForUpdate(productId)
                .orElseThrow(() -> new ResourceNotFoundException("Inventory not found for product id: " + productId));

        if (request.getQuantity() < inventory.getReservedQuantity()) {
            throw new BusinessException("Quantity cannot be lower than currently reserved stock");
        }

        int delta = request.getQuantity() - inventory.getQuantity();
        inventory.setQuantity(request.getQuantity());
        inventory.setSource(InventorySource.MANUAL);
        inventory.setLastSyncedAt(LocalDateTime.now());
        inventory.setSupplierReportedQuantity(null);
        inventory.setInventoryDiscrepancy(false);

        if (request.getLowStockThreshold() != null) inventory.setLowStockThreshold(request.getLowStockThreshold());
        Inventory saved = inventoryRepository.save(inventory);

        if (delta != 0) {
            String reason = request.getReason() == null || request.getReason().isBlank()
                    ? "Manual stock balance adjustment submitted through the legacy Admin stock endpoint"
                    : request.getReason().trim();
            if (reason.length() > 500) throw new BusinessException("Stock adjustment reason must not exceed 500 characters");
            appendMovement(
                    inventory.getProduct(), StockMovementType.MANUAL_ADJUSTMENT, delta, request.getQuantity(),
                    "ADMIN_STOCK_ADJUSTMENT", null, null, null, reason,
                    "manual-stock-adjustment:" + productId + ":" + UUID.randomUUID(), currentActor());
        }
        return mapToResponse(saved);
    }

    private void appendMovement(
            Product product,
            StockMovementType movementType,
            int quantityDelta,
            int resultingBalance,
            String sourceType,
            Long sourceId,
            Long sourceLineId,
            Long purchaseReceiptItemId,
            String reason,
            String idempotencyKey,
            String performedBy) {
        if (quantityDelta == 0) return;
        stockMovementRepository.saveAndFlush(StockMovement.builder()
                .product(product)
                .movementType(movementType)
                .quantityDelta(quantityDelta)
                .resultingBalance(resultingBalance)
                .sourceType(sourceType)
                .sourceId(sourceId)
                .sourceLineId(sourceLineId)
                .purchaseReceiptItemId(purchaseReceiptItemId)
                .idempotencyKey(idempotencyKey)
                .reason(reason)
                .performedBy(performedBy == null || performedBy.isBlank() ? "SYSTEM" : performedBy)
                .build());
    }

    private String currentActor() {
        Authentication authentication = SecurityContextHolder.getContext().getAuthentication();
        if (authentication == null || !authentication.isAuthenticated()
                || "anonymousUser".equals(authentication.getPrincipal())) return "SYSTEM";
        return authentication.getName();
    }

    private boolean isKnown(Inventory inventory) {
        if (inventory.getSource() == InventorySource.MANUAL) return true;
        if (inventory.getLastSyncedAt() == null) return false;

        long ageMs = java.time.Duration.between(
                inventory.getLastSyncedAt(), LocalDateTime.now()).toMillis();
        return ageMs >= 0 && ageMs <= staleAfterMs;
    }

    private void refreshDiscrepancy(Inventory inventory) {
        Integer supplierReported = inventory.getSupplierReportedQuantity();
        inventory.setInventoryDiscrepancy(
                supplierReported != null
                        && supplierReported < inventory.getReservedQuantity());
    }

    private InventoryResponse mapToResponse(Inventory inventory) {
        int available = Math.max(0, inventory.getQuantity() - inventory.getReservedQuantity());
        boolean known = isKnown(inventory);

        return InventoryResponse.builder()
                .id(inventory.getId())
                .productId(inventory.getProduct().getId())
                .quantity(inventory.getQuantity())
                .reservedQuantity(inventory.getReservedQuantity())
                .availableQuantity(available)
                .lowStockThreshold(inventory.getLowStockThreshold())
                .isLowStock(known && available <= inventory.getLowStockThreshold())
                .availability(!known ? PublicAvailability.UNKNOWN :
                        (available > 0 ? PublicAvailability.IN_STOCK : PublicAvailability.OUT_OF_STOCK))
                .source(inventory.getSource())
                .lastSyncedAt(inventory.getLastSyncedAt())
                .supplierReportedQuantity(inventory.getSupplierReportedQuantity())
                .inventoryDiscrepancy(Boolean.TRUE.equals(inventory.getInventoryDiscrepancy()))
                .build();
    }
}
