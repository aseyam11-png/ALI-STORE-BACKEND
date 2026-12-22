package com.store.purchasing.service;

import com.store.common.exception.BusinessException;
import com.store.common.exception.ConflictException;
import com.store.common.exception.ResourceNotFoundException;
import com.store.common.response.PageResponse;
import com.store.inventory.service.InventoryService;
import com.store.product.entity.Product;
import com.store.product.repository.ProductRepository;
import com.store.purchasing.dto.*;
import com.store.purchasing.entity.*;
import com.store.purchasing.repository.PurchaseReceiptItemRepository;
import com.store.purchasing.repository.PurchaseReceiptRepository;
import com.store.purchasing.repository.PurchaseRepository;
import com.store.supplier.entity.Supplier;
import com.store.supplier.entity.SupplierStatus;
import com.store.supplier.repository.SupplierRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.LocalDateTime;
import java.util.*;
import java.util.stream.Collectors;

@Service
@RequiredArgsConstructor
public class PurchaseService {

    private final SupplierRepository supplierRepository;
    private final ProductRepository productRepository;
    private final PurchaseRepository purchaseRepository;
    private final PurchaseReceiptRepository receiptRepository;
    private final PurchaseReceiptItemRepository receiptItemRepository;
    private final InventoryService inventoryService;

    @Transactional
    public PurchaseResponse createPurchase(PurchaseCreateRequest request, String rawIdempotencyKey) {
        String idempotencyKey = requireIdempotencyKey(rawIdempotencyKey);
        Supplier supplier = supplierRepository.findByIdForUpdate(request.getSupplierId())
                .orElseThrow(() -> new ResourceNotFoundException(
                        "Supplier not found with id: " + request.getSupplierId()));
        String currency = request.getCurrency().trim().toUpperCase(Locale.ROOT);
        if (!currency.matches("[A-Z]{3}")) {
            throw new BusinessException("Purchase currency must be a three-letter code");
        }
        String requestHash = hashPurchaseRequest(request, currency);

        Purchase existing = purchaseRepository
                .findBySupplierIdAndIdempotencyKey(supplier.getId(), idempotencyKey)
                .orElse(null);
        if (existing != null) {
            if (!existing.getRequestHash().equals(requestHash)) {
                throw new ConflictException("Idempotency-Key was already used with a different purchase payload");
            }
            return mapPurchase(existing);
        }
        if (supplier.getStatus() != SupplierStatus.ACTIVE) {
            throw new BusinessException("An inactive supplier cannot be used for a new purchase");
        }

        Set<Long> requestedProductIds = new HashSet<>();
        Purchase purchase = Purchase.builder()
                .supplier(supplier)
                .purchaseDate(request.getPurchaseDate())
                .supplierInvoiceNumber(normalizeOptional(request.getSupplierInvoiceNumber()))
                .currency(currency)
                .status(PurchaseStatus.OPEN)
                .idempotencyKey(idempotencyKey)
                .requestHash(requestHash)
                .notes(normalizeOptional(request.getNotes()))
                .build();

        for (PurchaseLineRequest lineRequest : request.getItems()) {
            if (!requestedProductIds.add(lineRequest.getProductId())) {
                throw new BusinessException("A product may appear only once in a purchase document");
            }
            Product product = productRepository.findById(lineRequest.getProductId())
                    .orElseThrow(() -> new ResourceNotFoundException(
                            "Product not found with id: " + lineRequest.getProductId()));
            inventoryService.initializeForProduct(product);

            PurchaseItem item = PurchaseItem.builder()
                    .purchase(purchase)
                    .product(product)
                    .productNameSnapshot(product.getName())
                    .productSkuSnapshot(product.getSku())
                    .orderedQuantity(lineRequest.getQuantity())
                    .receivedQuantity(0)
                    .unitCost(lineRequest.getUnitCost())
                    .build();
            purchase.getItems().add(item);
        }

        return mapPurchase(purchaseRepository.saveAndFlush(purchase));
    }

    @Transactional(readOnly = true)
    public PageResponse<PurchaseResponse> getPurchases(Pageable pageable) {
        Pageable bounded = org.springframework.data.domain.PageRequest.of(
                pageable.getPageNumber(), Math.min(pageable.getPageSize(), 100), pageable.getSort());
        Page<PurchaseResponse> page = purchaseRepository.findAllByOrderByPurchaseDateDescIdDesc(bounded)
                .map(this::mapPurchase);
        return PageResponse.of(page.getContent(), page.getNumber(), page.getSize(),
                page.getTotalElements(), page.getTotalPages(), page.isLast());
    }

    @Transactional(readOnly = true)
    public PurchaseResponse getPurchase(Long purchaseId) {
        Purchase purchase = purchaseRepository.findById(purchaseId)
                .orElseThrow(() -> new ResourceNotFoundException("Purchase not found with id: " + purchaseId));
        return mapPurchase(purchase);
    }

    @Transactional
    public PurchaseReceiptResponse receiveGoods(
            Long purchaseId,
            PurchaseReceiptRequest request,
            String rawIdempotencyKey) {
        String idempotencyKey = requireIdempotencyKey(rawIdempotencyKey);
        Purchase purchase = purchaseRepository.findByIdForUpdate(purchaseId)
                .orElseThrow(() -> new ResourceNotFoundException("Purchase not found with id: " + purchaseId));

        String requestHash = hashReceiptRequest(request);
        PurchaseReceipt existing = receiptRepository
                .findByPurchaseIdAndIdempotencyKey(purchaseId, idempotencyKey)
                .orElse(null);
        if (existing != null) {
            if (!existing.getRequestHash().equals(requestHash)) {
                throw new ConflictException("Idempotency-Key was already used with a different receipt payload");
            }
            return mapReceipt(existing);
        }

        if (purchase.getStatus() == PurchaseStatus.CANCELLED) {
            throw new BusinessException("Goods cannot be received against a cancelled purchase");
        }
        if (purchase.getStatus() == PurchaseStatus.RECEIVED) {
            throw new BusinessException("This purchase has already been fully received");
        }

        Map<Long, PurchaseItem> purchaseItems = purchase.getItems().stream()
                .collect(Collectors.toMap(PurchaseItem::getId, item -> item));
        Set<Long> seenItemIds = new HashSet<>();
        List<Map.Entry<PurchaseItem, Integer>> acceptedLines = new ArrayList<>();

        for (PurchaseReceiptLineRequest line : request.getItems()) {
            if (!seenItemIds.add(line.getPurchaseItemId())) {
                throw new BusinessException("A purchase line may appear only once in a receipt");
            }
            PurchaseItem purchaseItem = purchaseItems.get(line.getPurchaseItemId());
            if (purchaseItem == null) {
                throw new BusinessException("Purchase line does not belong to this purchase: "
                        + line.getPurchaseItemId());
            }
            int remaining = purchaseItem.getOrderedQuantity() - purchaseItem.getReceivedQuantity();
            if (line.getQuantity() > remaining) {
                throw new BusinessException("Receipt quantity exceeds the remaining quantity for purchase line "
                        + purchaseItem.getId());
            }
            acceptedLines.add(Map.entry(purchaseItem, line.getQuantity()));
        }

        // Acquire inventory row locks in a stable product order. This avoids
        // opposite-order multi-product receipts deadlocking each other.
        acceptedLines.sort(Comparator.comparing(line -> line.getKey().getProduct().getId()));

        String actor = currentActor();
        PurchaseReceipt receipt = PurchaseReceipt.builder()
                .purchase(purchase)
                .receivedAt(LocalDateTime.now())
                .idempotencyKey(idempotencyKey)
                .requestHash(requestHash)
                .note(normalizeOptional(request.getNote()))
                .receivedBy(actor)
                .build();
        receiptRepository.saveAndFlush(receipt);

        for (Map.Entry<PurchaseItem, Integer> acceptedLine : acceptedLines) {
            PurchaseItem purchaseItem = acceptedLine.getKey();
            int quantity = acceptedLine.getValue();

            PurchaseReceiptItem receiptItem = PurchaseReceiptItem.builder()
                    .receipt(receipt)
                    .purchaseItem(purchaseItem)
                    .product(purchaseItem.getProduct())
                    .quantity(quantity)
                    .unitCost(purchaseItem.getUnitCost())
                    .build();
            receiptItemRepository.saveAndFlush(receiptItem);

            inventoryService.receivePurchaseReceiptStock(
                    purchaseItem.getProduct().getId(),
                    quantity,
                    receipt.getId(),
                    receiptItem.getId(),
                    actor);

            purchaseItem.setReceivedQuantity(purchaseItem.getReceivedQuantity() + quantity);
            receipt.getItems().add(receiptItem);
        }

        boolean allReceived = purchase.getItems().stream()
                .allMatch(item -> Objects.equals(item.getReceivedQuantity(), item.getOrderedQuantity()));
        purchase.setStatus(allReceived ? PurchaseStatus.RECEIVED : PurchaseStatus.PARTIALLY_RECEIVED);
        purchaseRepository.save(purchase);
        return mapReceipt(receipt);
    }

    private PurchaseResponse mapPurchase(Purchase purchase) {
        List<PurchaseLineResponse> lines = purchase.getItems().stream()
                .map(item -> PurchaseLineResponse.builder()
                        .id(item.getId())
                        .productId(item.getProduct().getId())
                        .productName(item.getProductNameSnapshot())
                        .productSku(item.getProductSkuSnapshot())
                        .orderedQuantity(item.getOrderedQuantity())
                        .receivedQuantity(item.getReceivedQuantity())
                        .remainingQuantity(item.getOrderedQuantity() - item.getReceivedQuantity())
                        .unitCost(item.getUnitCost())
                        .lineTotal(item.getUnitCost().multiply(java.math.BigDecimal.valueOf(item.getOrderedQuantity())))
                        .build())
                .toList();

        java.math.BigDecimal total = lines.stream()
                .map(PurchaseLineResponse::getLineTotal)
                .reduce(java.math.BigDecimal.ZERO, java.math.BigDecimal::add);
        int orderedUnits = lines.stream().mapToInt(PurchaseLineResponse::getOrderedQuantity).sum();
        int receivedUnits = lines.stream().mapToInt(PurchaseLineResponse::getReceivedQuantity).sum();

        return PurchaseResponse.builder()
                .id(purchase.getId())
                .supplierId(purchase.getSupplier().getId())
                .supplierName(purchase.getSupplier().getName())
                .purchaseDate(purchase.getPurchaseDate())
                .supplierInvoiceNumber(purchase.getSupplierInvoiceNumber())
                .currency(purchase.getCurrency())
                .status(purchase.getStatus())
                .notes(purchase.getNotes())
                .idempotencyKey(purchase.getIdempotencyKey())
                .totalAmount(total)
                .orderedUnits(orderedUnits)
                .receivedUnits(receivedUnits)
                .createdAt(purchase.getCreatedAt())
                .items(lines)
                .build();
    }

    private PurchaseReceiptResponse mapReceipt(PurchaseReceipt receipt) {
        List<PurchaseReceiptLineResponse> lines = receipt.getItems().stream()
                .map(item -> PurchaseReceiptLineResponse.builder()
                        .id(item.getId())
                        .purchaseItemId(item.getPurchaseItem().getId())
                        .productId(item.getProduct().getId())
                        .productName(item.getPurchaseItem().getProductNameSnapshot())
                        .quantity(item.getQuantity())
                        .unitCost(item.getUnitCost())
                        .build())
                .toList();

        return PurchaseReceiptResponse.builder()
                .id(receipt.getId())
                .purchaseId(receipt.getPurchase().getId())
                .receivedAt(receipt.getReceivedAt())
                .idempotencyKey(receipt.getIdempotencyKey())
                .note(receipt.getNote())
                .receivedBy(receipt.getReceivedBy())
                .items(lines)
                .build();
    }

    private String requireIdempotencyKey(String rawKey) {
        if (rawKey == null || rawKey.isBlank()) {
            throw new BusinessException("Idempotency-Key header is required");
        }
        String key = rawKey.trim();
        if (key.length() > 100) {
            throw new BusinessException("Idempotency-Key must not exceed 100 characters");
        }
        return key;
    }

    private String hashPurchaseRequest(PurchaseCreateRequest request, String currency) {
        StringBuilder canonical = new StringBuilder();
        appendHashField(canonical, String.valueOf(request.getSupplierId()));
        appendHashField(canonical, String.valueOf(request.getPurchaseDate()));
        appendHashField(canonical, currency);
        appendHashField(canonical, normalizeOptional(request.getSupplierInvoiceNumber()));
        appendHashField(canonical, normalizeOptional(request.getNotes()));
        request.getItems().stream()
                .sorted(Comparator.comparing(PurchaseLineRequest::getProductId))
                .forEach(item -> {
                    appendHashField(canonical, String.valueOf(item.getProductId()));
                    appendHashField(canonical, String.valueOf(item.getQuantity()));
                    appendHashField(canonical, item.getUnitCost().stripTrailingZeros().toPlainString());
                });
        return sha256(canonical.toString());
    }

    private String hashReceiptRequest(PurchaseReceiptRequest request) {
        StringBuilder canonical = new StringBuilder();
        appendHashField(canonical, normalizeOptional(request.getNote()));
        request.getItems().stream()
                .sorted(Comparator.comparing(PurchaseReceiptLineRequest::getPurchaseItemId))
                .forEach(item -> {
                    appendHashField(canonical, String.valueOf(item.getPurchaseItemId()));
                    appendHashField(canonical, String.valueOf(item.getQuantity()));
                });
        return sha256(canonical.toString());
    }

    private void appendHashField(StringBuilder canonical, String value) {
        String normalized = value == null ? "" : value;
        canonical.append(normalized.length()).append(':').append(normalized).append(';');
    }

    private String sha256(String value) {
        try {
            byte[] digest = MessageDigest.getInstance("SHA-256")
                    .digest(value.getBytes(StandardCharsets.UTF_8));
            return HexFormat.of().formatHex(digest);
        } catch (NoSuchAlgorithmException ex) {
            throw new IllegalStateException("SHA-256 is unavailable", ex);
        }
    }

    private String normalizeOptional(String value) {
        return value == null || value.isBlank() ? null : value.trim();
    }

    private String currentActor() {
        Authentication authentication = SecurityContextHolder.getContext().getAuthentication();
        if (authentication == null || !authentication.isAuthenticated()
                || "anonymousUser".equals(authentication.getPrincipal())) {
            return "SYSTEM";
        }
        return authentication.getName();
    }
}
