package com.store.inventory.entity;

import com.store.common.entity.BaseEntity;
import com.store.inventory.enums.StockMovementType;
import com.store.product.entity.Product;
import jakarta.persistence.*;
import lombok.*;

@Entity
@Table(name = "stock_movements")
@Getter
@NoArgsConstructor
@AllArgsConstructor
@Builder
public class StockMovement extends BaseEntity {

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "product_id", nullable = false)
    private Product product;

    @Enumerated(EnumType.STRING)
    @Column(name = "movement_type", nullable = false, length = 40)
    private StockMovementType movementType;

    @Column(name = "quantity_delta", nullable = false)
    private Integer quantityDelta;

    @Column(name = "resulting_balance", nullable = false)
    private Integer resultingBalance;

    @Column(name = "source_type", nullable = false, length = 40)
    private String sourceType;

    @Column(name = "source_id")
    private Long sourceId;

    @Column(name = "source_line_id")
    private Long sourceLineId;

    @Column(name = "purchase_receipt_item_id", unique = true)
    private Long purchaseReceiptItemId;

    @Column(name = "idempotency_key", nullable = false, unique = true, length = 180)
    private String idempotencyKey;

    @Column(nullable = false, length = 500)
    private String reason;

    @Column(name = "performed_by", nullable = false)
    private String performedBy;

    @PreUpdate
    protected void preventUpdate() {
        throw new IllegalStateException("Stock movement history is immutable");
    }

    @PreRemove
    protected void preventDelete() {
        throw new IllegalStateException("Stock movement history cannot be deleted");
    }
}
