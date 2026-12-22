
package com.store.purchasing;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.store.auth.service.JwtService;
import com.store.category.entity.Category;
import com.store.category.repository.CategoryRepository;
import com.store.inventory.entity.Inventory;
import com.store.inventory.enums.InventorySource;
import com.store.inventory.repository.InventoryRepository;
import com.store.inventory.repository.StockMovementRepository;
import com.store.product.entity.Product;
import com.store.product.enums.ProductStatus;
import com.store.product.repository.ProductRepository;
import com.store.purchasing.entity.Purchase;
import com.store.purchasing.entity.PurchaseStatus;
import com.store.purchasing.repository.PurchaseRepository;
import com.store.purchasing.repository.PurchaseReceiptRepository;
import com.store.supplier.entity.Supplier;
import com.store.supplier.repository.SupplierRepository;
import com.store.user.entity.Role;
import com.store.user.entity.User;
import com.store.user.repository.RoleRepository;
import com.store.user.repository.UserRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.core.userdetails.UserDetails;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.util.Collections;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.MOCK)
@AutoConfigureMockMvc
@ActiveProfiles("test")
@Transactional
class PurchaseServiceIntegrationTest {

    @Autowired private MockMvc mockMvc;
    @Autowired private ObjectMapper objectMapper;
    @Autowired private RoleRepository roleRepository;
    @Autowired private UserRepository userRepository;
    @Autowired private PasswordEncoder passwordEncoder;
    @Autowired private JwtService jwtService;
    @Autowired private CategoryRepository categoryRepository;
    @Autowired private ProductRepository productRepository;
    @Autowired private SupplierRepository supplierRepository;
    @Autowired private InventoryRepository inventoryRepository;
    @Autowired private PurchaseRepository purchaseRepository;
    @Autowired private PurchaseReceiptRepository receiptRepository;
    @Autowired private StockMovementRepository movementRepository;

    private User admin;
    private Supplier supplier;
    private Product product;
    private String token;
    private String customerToken;

    @BeforeEach
    void setUp() {
        Role adminRole = roleRepository.findByName("ROLE_ADMIN")
                .orElseGet(() -> roleRepository.save(Role.builder()
                        .name("ROLE_ADMIN").description("Administrator role").build()));
        admin = userRepository.save(User.builder()
                .firstName("Purchase").lastName("Admin").email("purchase-admin@example.com")
                .password(passwordEncoder.encode("Password123")).phoneNumber("0")
                .isEnabled(true).role(adminRole).build());
        UserDetails details = new org.springframework.security.core.userdetails.User(
                admin.getEmail(), admin.getPassword(),
                Collections.singletonList(new SimpleGrantedAuthority(adminRole.getName())));
        token = jwtService.generateToken(details);

        Role customerRole = roleRepository.findByName("ROLE_USER")
                .orElseGet(() -> roleRepository.save(Role.builder()
                        .name("ROLE_USER").description("Standard customer role").build()));
        User customer = userRepository.save(User.builder()
                .firstName("Regular").lastName("Customer").email("purchase-customer@example.com")
                .password(passwordEncoder.encode("Password123")).phoneNumber("0")
                .isEnabled(true).role(customerRole).build());
        UserDetails customerDetails = new org.springframework.security.core.userdetails.User(
                customer.getEmail(), customer.getPassword(),
                Collections.singletonList(new SimpleGrantedAuthority(customerRole.getName())));
        customerToken = jwtService.generateToken(customerDetails);

        supplier = supplierRepository.save(Supplier.builder()
                .externalCode("MANUAL-PURCHASE-SUPPLIER").name("Local Gaza Supplier")
                .phoneNumber("0590000000").governorate("Gaza").area("City")
                .status(com.store.supplier.entity.SupplierStatus.ACTIVE).build());
        Category category = categoryRepository.save(Category.builder()
                .name("Purchase Test Category").slug("purchase-test-category").active(true).build());
        product = productRepository.save(Product.builder()
                .name("Purchase Test Product").slug("purchase-test-product")
                .price(new BigDecimal("30.00")).currency("USD").sku("PURCHASE-TEST-001")
                .status(ProductStatus.DRAFT).category(category).build());
        inventoryRepository.save(Inventory.builder()
                .product(product).quantity(4).reservedQuantity(0).lowStockThreshold(2)
                .source(InventorySource.MANUAL).lastSyncedAt(java.time.LocalDateTime.now()).build());
    }

    private String purchasePayload(int quantity) throws Exception {
        return objectMapper.writeValueAsString(Map.of(
                "supplierId", supplier.getId(), "purchaseDate", "2026-12-22",
                "currency", "USD", "supplierInvoiceNumber", "INV-LOCAL-001",
                "items", java.util.List.of(Map.of(
                        "productId", product.getId(), "quantity", quantity,
                        "unitCost", new BigDecimal("12.50")))));
    }

    private long createPurchase(int quantity, String key) throws Exception {
        String response = mockMvc.perform(post("/api/v1/admin/purchases")
                        .header("Authorization", "Bearer " + token)
                        .header("Idempotency-Key", key)
                        .contentType(MediaType.APPLICATION_JSON).content(purchasePayload(quantity)))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.data.currency").value("USD"))
                .andReturn().getResponse().getContentAsString();
        return objectMapper.readTree(response).path("data").path("id").asLong();
    }

    private long purchaseItemId(long purchaseId) {
        Purchase purchase = purchaseRepository.findById(purchaseId).orElseThrow();
        return purchase.getItems().get(0).getId();
    }

    private String receiptPayload(long purchaseItemId, int quantity) throws Exception {
        return objectMapper.writeValueAsString(Map.of(
                "note", "Physical quantity counted at receiving",
                "items", java.util.List.of(Map.of(
                        "purchaseItemId", purchaseItemId, "quantity", quantity))));
    }

    @Test
    void purchaseCreation_isIdempotentForSameSupplierAndPayload() throws Exception {
        long first = createPurchase(5, "purchase-create-001");
        long retry = createPurchase(5, "purchase-create-001");
        assertEquals(first, retry);
        assertEquals(1, purchaseRepository.count());
    }

    @Test
    void receiptRetry_doesNotIncreaseInventoryOrCreateAnotherMovement() throws Exception {
        long purchaseId = createPurchase(5, "purchase-create-002");
        long lineId = purchaseItemId(purchaseId);
        String body = receiptPayload(lineId, 3);

        String first = mockMvc.perform(post("/api/v1/admin/purchases/" + purchaseId + "/receipts")
                        .header("Authorization", "Bearer " + token).header("Idempotency-Key", "receipt-once-001")
                        .contentType(MediaType.APPLICATION_JSON).content(body))
                .andExpect(status().isCreated()).andReturn().getResponse().getContentAsString();
        String retry = mockMvc.perform(post("/api/v1/admin/purchases/" + purchaseId + "/receipts")
                        .header("Authorization", "Bearer " + token).header("Idempotency-Key", "receipt-once-001")
                        .contentType(MediaType.APPLICATION_JSON).content(body))
                .andExpect(status().isCreated()).andReturn().getResponse().getContentAsString();

        long firstReceiptId = objectMapper.readTree(first).path("data").path("id").asLong();
        long retryReceiptId = objectMapper.readTree(retry).path("data").path("id").asLong();
        assertEquals(firstReceiptId, retryReceiptId);
        assertEquals(7, inventoryRepository.findByProductId(product.getId()).orElseThrow().getQuantity());
        assertEquals(1, receiptRepository.countByPurchaseId(purchaseId));
        assertEquals(1, movementRepository.countByProductId(product.getId()));
    }

    @Test
    void reusingReceiptKeyWithDifferentPayload_isRejectedWithoutChangingStock() throws Exception {
        long purchaseId = createPurchase(5, "purchase-create-003");
        long lineId = purchaseItemId(purchaseId);
        mockMvc.perform(post("/api/v1/admin/purchases/" + purchaseId + "/receipts")
                        .header("Authorization", "Bearer " + token).header("Idempotency-Key", "receipt-key-conflict")
                        .contentType(MediaType.APPLICATION_JSON).content(receiptPayload(lineId, 2)))
                .andExpect(status().isCreated());
        mockMvc.perform(post("/api/v1/admin/purchases/" + purchaseId + "/receipts")
                        .header("Authorization", "Bearer " + token).header("Idempotency-Key", "receipt-key-conflict")
                        .contentType(MediaType.APPLICATION_JSON).content(receiptPayload(lineId, 3)))
                .andExpect(status().isConflict());

        assertEquals(6, inventoryRepository.findByProductId(product.getId()).orElseThrow().getQuantity());
        assertEquals(1, receiptRepository.countByPurchaseId(purchaseId));
        assertEquals(1, movementRepository.countByProductId(product.getId()));
    }

    @Test
    void partialReceipts_accumulateOnlyPhysicallyReceivedQuantities() throws Exception {
        long purchaseId = createPurchase(5, "purchase-create-004");
        long lineId = purchaseItemId(purchaseId);
        mockMvc.perform(post("/api/v1/admin/purchases/" + purchaseId + "/receipts")
                        .header("Authorization", "Bearer " + token).header("Idempotency-Key", "receipt-partial-a")
                        .contentType(MediaType.APPLICATION_JSON).content(receiptPayload(lineId, 2)))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.data.items[0].quantity").value(2));
        mockMvc.perform(post("/api/v1/admin/purchases/" + purchaseId + "/receipts")
                        .header("Authorization", "Bearer " + token).header("Idempotency-Key", "receipt-partial-b")
                        .contentType(MediaType.APPLICATION_JSON).content(receiptPayload(lineId, 3)))
                .andExpect(status().isCreated());

        Purchase purchase = purchaseRepository.findById(purchaseId).orElseThrow();
        assertEquals(PurchaseStatus.RECEIVED, purchase.getStatus());
        assertEquals(5, purchase.getItems().get(0).getReceivedQuantity());
        assertEquals(9, inventoryRepository.findByProductId(product.getId()).orElseThrow().getQuantity());
        assertEquals(2, movementRepository.countByProductId(product.getId()));
    }

    @Test
    void receivingMoreThanOutstandingQuantity_isRejectedAtomically() throws Exception {
        long purchaseId = createPurchase(5, "purchase-create-005");
        long lineId = purchaseItemId(purchaseId);
        mockMvc.perform(post("/api/v1/admin/purchases/" + purchaseId + "/receipts")
                        .header("Authorization", "Bearer " + token).header("Idempotency-Key", "receipt-over-quantity")
                        .contentType(MediaType.APPLICATION_JSON).content(receiptPayload(lineId, 6)))
                .andExpect(status().isBadRequest());

        assertEquals(4, inventoryRepository.findByProductId(product.getId()).orElseThrow().getQuantity());
        assertEquals(0, receiptRepository.countByPurchaseId(purchaseId));
        assertEquals(0, movementRepository.countByProductId(product.getId()));
    }

    @Test
    void nonAdminCannotCreatePurchase() throws Exception {
        mockMvc.perform(post("/api/v1/admin/purchases")
                        .header("Authorization", "Bearer " + customerToken)
                        .header("Idempotency-Key", "customer-must-not-purchase")
                        .contentType(MediaType.APPLICATION_JSON).content(purchasePayload(1)))
                .andExpect(status().isForbidden());
    }
}
