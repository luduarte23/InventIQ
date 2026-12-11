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
import org.springframework.transaction.annotation.Transactional;

import com.inventiq.application.security.AuthenticatedUser;
import com.inventiq.domain.model.Batch;
import com.inventiq.domain.model.Product;
import com.inventiq.domain.model.PurchaseOrder;
import com.inventiq.domain.model.PurchaseOrderLine;
import com.inventiq.domain.model.Role;
import com.inventiq.domain.model.Sale;
import com.inventiq.domain.model.SaleItem;
import com.inventiq.domain.model.Settings;
import com.inventiq.domain.model.Supplier;
import com.inventiq.domain.port.BatchRepository;
import com.inventiq.domain.port.ProductRepository;
import com.inventiq.domain.port.PurchaseOrderRepository;
import com.inventiq.domain.port.SaleRepository;
import com.inventiq.domain.port.SettingsRepository;
import com.inventiq.domain.port.SupplierRepository;
import com.inventiq.domain.port.UserRepository;
import com.inventiq.support.TestUsers;

/**
 * D14: las sugerencias del mínimo de C (C11) integradas en el detalle del pedido de D (D7).
 * "Agregar todas" las suma marcadas, y editar cantidades después no les quita la marca.
 */
@SpringBootTest
@AutoConfigureMockMvc
@Transactional
class MoqSuggestionsInOrderTest {

    @Autowired private MockMvc mockMvc;
    @Autowired private UserRepository users;
    @Autowired private SupplierRepository suppliers;
    @Autowired private ProductRepository products;
    @Autowired private PurchaseOrderRepository orders;
    @Autowired private BatchRepository batches;
    @Autowired private SaleRepository sales;
    @Autowired private SettingsRepository settings;

    private Long orderId;
    private Long base;
    private Long fast;
    private Long slow;

    /** Proveedor con mínimo de $ 50.000, borrador de $ 20.000 y dos productos con ventas. */
    @BeforeEach
    void aDraftBelowTheMinimum() {
        Settings config = settings.get();
        config.changeWeeklyBudget(new BigDecimal("500000"));
        settings.save(config);
        Long supplierId = suppliers.save(new Supplier(null, "Proveedor con mínimo D14", "+573001112288",
                2, new BigDecimal("50000"), null, true)).getId();
        base = products.save(product("9990009990051", "Producto base D14", supplierId)).getId();
        fast = products.save(product("9990009990052", "Producto rápido D14", supplierId)).getId();
        slow = products.save(product("9990009990053", "Producto lento D14", supplierId)).getId();
        sold(fast, 30);
        sold(slow, 10);
        PurchaseOrder draft = PurchaseOrder.draft(supplierId, Instant.now());
        draft.addLine(new PurchaseOrderLine(null, null, base, 10, 0, new BigDecimal("2000"), false));
        orderId = orders.save(draft).getId();
    }

    private static Product product(String barcode, String name, Long supplierId) {
        return new Product(null, barcode, name, new BigDecimal("3000"), new BigDecimal("2000"),
                false, supplierId, 0, 0, true, null);
    }

    /** Ventas de ayer: con historial, el producto se puede sugerir. */
    private void sold(Long productId, int units) {
        Long batchId = batches.save(new Batch(null, productId, units, 0, null, Instant.now(),
                new BigDecimal("2000"), null, null, null)).getId();
        Long cashier = users.findByUsername("cajero").orElseThrow().getId();
        Instant yesterday = Instant.now().minus(1, ChronoUnit.DAYS);
        sales.save(new Sale(null, cashier, yesterday, yesterday, List.of(
                new SaleItem(null, null, productId, batchId, units, new BigDecimal("3000"), null))));
    }

    private RequestPostProcessor realAdmin() {
        Long id = users.findByUsername("admin").orElseThrow().getId();
        return TestUsers.as(new AuthenticatedUser(id, "admin", Role.ADMIN));
    }

    @Test
    void theDetailOffersToAddEverySuggestionAtOnce() throws Exception {
        mockMvc.perform(get("/orders/" + orderId).with(TestUsers.admin()))
                .andExpect(content().string(containsString("Producto rápido D14")))
                .andExpect(content().string(containsString("Producto lento D14")))
                .andExpect(content().string(containsString("Agregar todas")));
    }

    @Test
    void addingAllAndThenEditingQuantitiesKeepsTheSuggestedMark() throws Exception {
        // "Agregar todas": las dos sugerencias en un solo envío.
        mockMvc.perform(post("/orders/" + orderId + "/lines").with(realAdmin()).with(csrf())
                        .param("productId", fast.toString(), slow.toString())
                        .param("quantity", "7", "3")
                        .param("addedByMoq", "true", "true"))
                .andExpect(redirectedUrl("/orders/" + orderId));
        assertEquals(3, orders.findById(orderId).orElseThrow().getLines().size());

        // "Guardar cantidades" con las tres líneas, como las manda el formulario de D7.
        mockMvc.perform(post("/orders/" + orderId + "/lines").with(realAdmin()).with(csrf())
                        .param("productId", base.toString(), fast.toString(), slow.toString())
                        .param("quantity", "12", "9", "3")
                        .param("addedByMoq", "false", "true", "true"))
                .andExpect(redirectedUrl("/orders/" + orderId));

        PurchaseOrder edited = orders.findById(orderId).orElseThrow();
        assertEquals(12, line(edited, base).getQuantityOrdered());
        assertEquals(9, line(edited, fast).getQuantityOrdered());
        assertTrue(line(edited, fast).isAddedByMoq());
        assertTrue(line(edited, slow).isAddedByMoq());
        mockMvc.perform(get("/orders/" + orderId).with(TestUsers.admin()))
                .andExpect(content().string(containsString("(sugerido para el mínimo)")));
    }

    @Test
    void removingASuggestedLineWithZeroStillWorks() throws Exception {
        mockMvc.perform(post("/orders/" + orderId + "/lines").with(realAdmin()).with(csrf())
                .param("productId", fast.toString()).param("quantity", "7").param("addedByMoq", "true"));

        mockMvc.perform(post("/orders/" + orderId + "/lines").with(realAdmin()).with(csrf())
                        .param("productId", base.toString(), fast.toString())
                        .param("quantity", "10", "0")
                        .param("addedByMoq", "false", "true"))
                .andExpect(redirectedUrl("/orders/" + orderId));

        assertEquals(1, orders.findById(orderId).orElseThrow().getLines().size());
    }

    private static PurchaseOrderLine line(PurchaseOrder order, Long productId) {
        return order.getLines().stream().filter(l -> l.getProductId().equals(productId)).findFirst().orElseThrow();
    }
}