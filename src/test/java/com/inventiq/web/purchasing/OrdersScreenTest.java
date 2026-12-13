package com.inventiq.web.purchasing;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.List;

import static org.hamcrest.Matchers.containsString;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import org.springframework.test.web.servlet.MockMvc;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import org.springframework.test.web.servlet.request.RequestPostProcessor;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.redirectedUrl;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;
import org.springframework.transaction.annotation.Transactional;

import com.inventiq.application.security.AuthenticatedUser;
import com.inventiq.domain.model.Batch;
import com.inventiq.domain.model.OrderStatus;
import com.inventiq.domain.model.Sale;
import com.inventiq.domain.model.SaleItem;
import com.inventiq.domain.model.Settings;
import com.inventiq.domain.port.BatchRepository;
import com.inventiq.domain.port.SaleRepository;
import com.inventiq.domain.port.SettingsRepository;
import com.inventiq.domain.model.Product;
import com.inventiq.domain.model.PurchaseOrder;
import com.inventiq.domain.model.PurchaseOrderLine;
import com.inventiq.domain.model.Role;
import com.inventiq.domain.model.Supplier;
import com.inventiq.domain.port.ProductRepository;
import com.inventiq.domain.port.PurchaseOrderRepository;
import com.inventiq.domain.port.SupplierRepository;
import com.inventiq.domain.port.UserRepository;
import com.inventiq.support.TestUsers;

/**
 * Pantalla de pedidos (D7) de punta a punta: borrador -> editar -> aprobar desde la lista ->
 * enviar. Usa el "admin" real porque aprobar se audita.
 */
@SpringBootTest
@AutoConfigureMockMvc
@Transactional
class OrdersScreenTest {

    @Autowired private MockMvc mockMvc;
    @Autowired private UserRepository users;
    @Autowired private SupplierRepository suppliers;
    @Autowired private ProductRepository products;
    @Autowired private PurchaseOrderRepository orders;
    @Autowired private BatchRepository batches;
    @Autowired private SaleRepository sales;
    @Autowired private SettingsRepository settings;

    private Long productId;
    private Long orderId;

    @BeforeEach
    void setUp() {
        Long supplierId = suppliers.save(new Supplier(null, "Proveedor de prueba D7", "+573001112233",
                2, null, null, true)).getId();
        productId = products.save(new Product(null, "9990009990001", "Producto de prueba D7",
                new BigDecimal("3000"), new BigDecimal("2000"), false, supplierId, 0, 0, true, null)).getId();
        PurchaseOrder draft = PurchaseOrder.draft(supplierId, Instant.parse("2026-11-15T15:00:00Z"));
        draft.addLine(new PurchaseOrderLine(null, null, productId, 10, 0, new BigDecimal("2000"), false));
        orderId = orders.save(draft).getId();
    }

    @Test
    void aDraftBelowTheMinimumShowsSuggestionsAndAddsThemMarked() throws Exception {
        // Presupuesto de 500.000 y un proveedor que pide 50.000; el borrador va en 20.000.
        Settings config = settings.get();
        config.changeWeeklyBudget(new BigDecimal("500000"));
        settings.save(config);
        Long supplierId = suppliers.save(new Supplier(null, "Proveedor con mínimo C11", "+573001112244",
                2, new BigDecimal("50000"), null, true)).getId();
        Long base = products.save(product("9990009990011", "Producto base C11", supplierId)).getId();
        Long fast = products.save(product("9990009990012", "Producto rápido C11", supplierId)).getId();
        // El producto rápido vendió 30 unidades ayer: tiene historial y por eso se sugiere.
        Long batchId = batches.save(new Batch(null, fast, 30, 0, null, Instant.now(),
                new BigDecimal("2000"), null, null, null)).getId();
        Long cashier = users.findByUsername("cajero").orElseThrow().getId();
        Instant yesterday = Instant.now().minus(1, ChronoUnit.DAYS);
        sales.save(new Sale(null, cashier, yesterday, yesterday, List.of(
                new SaleItem(null, null, fast, batchId, 30, new BigDecimal("3000"), null))));
        PurchaseOrder draft = PurchaseOrder.draft(supplierId, Instant.now());
        draft.addLine(new PurchaseOrderLine(null, null, base, 10, 0, new BigDecimal("2000"), false));
        Long id = orders.save(draft).getId();

        mockMvc.perform(get("/orders/" + id).with(TestUsers.admin()))
                .andExpect(content().string(containsString("Para llegar al pedido mínimo")))
                .andExpect(content().string(containsString("Producto rápido C11")));

        // "Agregar" manda la sugerencia al formulario de líneas, marcada como sugerida.
        mockMvc.perform(post("/orders/" + id + "/lines").with(realAdmin()).with(csrf())
                        .param("productId", fast.toString())
                        .param("quantity", "7")
                        .param("addedByMoq", "true"))
                .andExpect(redirectedUrl("/orders/" + id));
        assertTrue(orders.findById(id).orElseThrow().getLines().stream()
                .anyMatch(PurchaseOrderLine::isAddedByMoq));
    }

    private static Product product(String barcode, String name, Long supplierId) {
        return new Product(null, barcode, name, new BigDecimal("3000"), new BigDecimal("2000"),
                false, supplierId, 0, 0, true, null);
    }

    private RequestPostProcessor realAdmin() {
        Long id = users.findByUsername("admin").orElseThrow().getId();
        return TestUsers.as(new AuthenticatedUser(id, "admin", Role.ADMIN));
    }

    @Test
    void theListAndTheDetailOpen() throws Exception {
        mockMvc.perform(get("/orders").with(TestUsers.admin()))
                .andExpect(status().isOk())
                .andExpect(content().string(containsString("Proveedor de prueba D7")));
        mockMvc.perform(get("/orders/" + orderId).with(TestUsers.admin()))
                .andExpect(status().isOk())
                .andExpect(content().string(containsString("Producto de prueba D7")));
    }

    @Test
    void aDraftIsEditedApprovedFromTheListAndSent() throws Exception {
        // Con presupuesto: el borrador de 24.000 cabe en lo que queda de la semana.
        Settings config = settings.get();
        config.changeWeeklyBudget(new BigDecimal("500000"));
        settings.save(config);
        mockMvc.perform(post("/orders/" + orderId + "/lines").with(realAdmin()).with(csrf())
                        .param("productId", productId.toString())
                        .param("quantity", "12")
                        .param("addedByMoq", "false"))
                .andExpect(redirectedUrl("/orders/" + orderId));
        assertEquals(12, orders.findById(orderId).orElseThrow().getLines().get(0).getQuantityOrdered());

        mockMvc.perform(post("/orders/" + orderId + "/approve").with(realAdmin()).with(csrf()))
                .andExpect(redirectedUrl("/orders"));
        assertEquals(OrderStatus.APPROVED, orders.findById(orderId).orElseThrow().getStatus());

        mockMvc.perform(get("/orders/" + orderId).with(TestUsers.admin()))
                .andExpect(content().string(containsString("Hola Proveedor de prueba D7")));

        mockMvc.perform(post("/orders/" + orderId + "/send").with(realAdmin()).with(csrf()))
                .andExpect(redirectedUrl("/orders/" + orderId));
        assertEquals(OrderStatus.SENT, orders.findById(orderId).orElseThrow().getStatus());
    }
}