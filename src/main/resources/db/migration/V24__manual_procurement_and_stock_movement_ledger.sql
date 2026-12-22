-- Manual procurement and immutable stock movement foundation for the Gaza store-owned-stock model.
-- V24 deliberately follows V22/V23 used by the separate admin-auth/payment integration candidate.
ALTER TABLE suppliers
    ADD COLUMN IF NOT EXISTS phone_number VARCHAR(30),
    ADD COLUMN IF NOT EXISTS physical_address VARCHAR(500),
    ADD COLUMN IF NOT EXISTS governorate VARCHAR(100),
    ADD COLUMN IF NOT EXISTS area VARCHAR(150),
    ADD COLUMN IF NOT EXISTS notes VARCHAR(1000);

CREATE TABLE purchase_orders (
    id BIGSERIAL PRIMARY KEY,
    supplier_id BIGINT NOT NULL REFERENCES suppliers(id) ON DELETE RESTRICT,
    purchase_date DATE NOT NULL,
    supplier_invoice_number VARCHAR(120),
    currency VARCHAR(3) NOT NULL,
    status VARCHAR(24) NOT NULL DEFAULT 'OPEN'
        CHECK (status IN ('OPEN', 'PARTIALLY_RECEIVED', 'RECEIVED', 'CANCELLED')),
    idempotency_key VARCHAR(100) NOT NULL,
    request_hash VARCHAR(64) NOT NULL,
    notes VARCHAR(1000),
    created_at TIMESTAMP WITH TIME ZONE NOT NULL DEFAULT CURRENT_TIMESTAMP,
    updated_at TIMESTAMP WITH TIME ZONE NOT NULL DEFAULT CURRENT_TIMESTAMP,
    CONSTRAINT uk_purchase_orders_supplier_idempotency UNIQUE (supplier_id, idempotency_key)
);

CREATE INDEX idx_purchase_orders_supplier_date
    ON purchase_orders(supplier_id, purchase_date DESC, id DESC);
CREATE INDEX idx_purchase_orders_status_date
    ON purchase_orders(status, purchase_date DESC, id DESC);

CREATE TABLE purchase_items (
    id BIGSERIAL PRIMARY KEY,
    purchase_id BIGINT NOT NULL REFERENCES purchase_orders(id) ON DELETE RESTRICT,
    product_id BIGINT NOT NULL REFERENCES products(id) ON DELETE RESTRICT,
    product_name_snapshot VARCHAR(255) NOT NULL,
    product_sku_snapshot VARCHAR(100),
    ordered_quantity INTEGER NOT NULL CHECK (ordered_quantity >= 1),
    received_quantity INTEGER NOT NULL DEFAULT 0
        CHECK (received_quantity >= 0 AND received_quantity <= ordered_quantity),
    unit_cost NUMERIC(10, 2) NOT NULL CHECK (unit_cost > 0),
    created_at TIMESTAMP WITH TIME ZONE NOT NULL DEFAULT CURRENT_TIMESTAMP,
    updated_at TIMESTAMP WITH TIME ZONE NOT NULL DEFAULT CURRENT_TIMESTAMP,
    CONSTRAINT uk_purchase_items_purchase_product UNIQUE (purchase_id, product_id)
);

CREATE INDEX idx_purchase_items_product_id ON purchase_items(product_id);

CREATE TABLE purchase_receipts (
    id BIGSERIAL PRIMARY KEY,
    purchase_id BIGINT NOT NULL REFERENCES purchase_orders(id) ON DELETE RESTRICT,
    received_at TIMESTAMP WITH TIME ZONE NOT NULL DEFAULT CURRENT_TIMESTAMP,
    idempotency_key VARCHAR(100) NOT NULL,
    request_hash VARCHAR(64) NOT NULL,
    note VARCHAR(1000),
    received_by VARCHAR(255) NOT NULL,
    created_at TIMESTAMP WITH TIME ZONE NOT NULL DEFAULT CURRENT_TIMESTAMP,
    updated_at TIMESTAMP WITH TIME ZONE NOT NULL DEFAULT CURRENT_TIMESTAMP,
    CONSTRAINT uk_purchase_receipts_purchase_idempotency UNIQUE (purchase_id, idempotency_key)
);

CREATE INDEX idx_purchase_receipts_purchase_received
    ON purchase_receipts(purchase_id, received_at DESC, id DESC);

CREATE TABLE purchase_receipt_items (
    id BIGSERIAL PRIMARY KEY,
    receipt_id BIGINT NOT NULL REFERENCES purchase_receipts(id) ON DELETE RESTRICT,
    purchase_item_id BIGINT NOT NULL REFERENCES purchase_items(id) ON DELETE RESTRICT,
    product_id BIGINT NOT NULL REFERENCES products(id) ON DELETE RESTRICT,
    quantity INTEGER NOT NULL CHECK (quantity >= 1),
    unit_cost NUMERIC(10, 2) NOT NULL CHECK (unit_cost > 0),
    created_at TIMESTAMP WITH TIME ZONE NOT NULL DEFAULT CURRENT_TIMESTAMP,
    updated_at TIMESTAMP WITH TIME ZONE NOT NULL DEFAULT CURRENT_TIMESTAMP,
    CONSTRAINT uk_purchase_receipt_items_receipt_line UNIQUE (receipt_id, purchase_item_id)
);

CREATE INDEX idx_purchase_receipt_items_purchase_item
    ON purchase_receipt_items(purchase_item_id);

CREATE TABLE stock_movements (
    id BIGSERIAL PRIMARY KEY,
    product_id BIGINT NOT NULL REFERENCES products(id) ON DELETE RESTRICT,
    movement_type VARCHAR(40) NOT NULL CHECK (movement_type IN (
        'OPENING_BALANCE', 'LEGACY_UNVERIFIED_OPENING_BALANCE', 'GOODS_RECEIVED', 'SALE', 'SALE_REVERSAL',
        'CUSTOMER_RETURN', 'DAMAGE_WRITE_OFF', 'MANUAL_ADJUSTMENT',
        'SUPPLIER_SYNC_ADJUSTMENT'
    )),
    quantity_delta INTEGER NOT NULL CHECK (quantity_delta <> 0),
    resulting_balance INTEGER NOT NULL CHECK (resulting_balance >= 0),
    source_type VARCHAR(40) NOT NULL,
    source_id BIGINT,
    source_line_id BIGINT,
    purchase_receipt_item_id BIGINT UNIQUE
        REFERENCES purchase_receipt_items(id) ON DELETE RESTRICT,
    idempotency_key VARCHAR(180) NOT NULL UNIQUE,
    reason VARCHAR(500) NOT NULL,
    performed_by VARCHAR(255) NOT NULL,
    created_at TIMESTAMP WITH TIME ZONE NOT NULL DEFAULT CURRENT_TIMESTAMP,
    updated_at TIMESTAMP WITH TIME ZONE NOT NULL DEFAULT CURRENT_TIMESTAMP
);

CREATE INDEX idx_stock_movements_product_created
    ON stock_movements(product_id, created_at DESC, id DESC);
CREATE INDEX idx_stock_movements_source
    ON stock_movements(source_type, source_id, source_line_id);

-- Establish an auditable opening balance for existing inventory without changing
-- the current quantity. Zero balances need no movement row.
INSERT INTO stock_movements (
    product_id, movement_type, quantity_delta, resulting_balance,
    source_type, source_id, source_line_id, idempotency_key,
    reason, performed_by, created_at, updated_at
)
SELECT
    i.product_id, 'LEGACY_UNVERIFIED_OPENING_BALANCE', i.quantity, i.quantity,
    'LEGACY_INVENTORY_UNVERIFIED', i.id, i.id,
    'legacy-inventory-opening:' || i.id::TEXT,
    'Legacy aggregate balance carried forward for visibility only; physical ownership and receipt are unverified. Reconcile by physical stock count before treating it as store-owned stock.',
    'SYSTEM', COALESCE(i.created_at, CURRENT_TIMESTAMP),
    COALESCE(i.updated_at, CURRENT_TIMESTAMP)
FROM inventories i
WHERE i.quantity > 0;
