package com.inventiq.acceptance;

import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;

import com.inventiq.application.security.AuthenticatedUser;
import com.inventiq.domain.model.Batch;
import com.inventiq.domain.model.Product;
import com.inventiq.domain.model.Role;
import com.inventiq.domain.model.Sale;
import com.inventiq.domain.model.SaleItem;
import com.inventiq.domain.port.BatchRepository;
import com.inventiq.domain.port.ProductRepository;
import com.inventiq.domain.port.SaleRepository;
import com.inventiq.domain.port.UserRepository;
import com.inventiq.support.TestUsers;
import java.math.BigDecimal;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.temporal.ChronoUnit;
import org.springframework.boot.test.context.TestComponent;
import org.springframework.mock.web.MockHttpSession;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.springframework.test.web.servlet.request.RequestPostProcessor;

/**
 * Pasos que comparten las pruebas de aceptación (B17): preparan la tienda en H2 y usan la aplicación
 * por sus pantallas, con los usuarios reales, como lo haría una persona.
 */
@TestComponent
class AcceptanceStore {

    private final MockMvc mockMvc;
    private final ProductRepository products;
    private final BatchRepository batches;
    private final SaleRepository sales;
    private final UserRepository users;
    private final Clock clock;

    AcceptanceStore(MockMvc mockMvc, ProductRepository products, BatchRepository batches,
                    SaleRepository sales, UserRepository users, Clock clock) {
        this.mockMvc = mockMvc;
        this.products = products;
        this.batches = batches;
        this.sales = sales;
        this.users = users;
        this.clock = clock;
    }

    // ---------- Dado (Given) ----------

    LocalDate today() {
        return LocalDate.now(clock);
    }

    /** Producto perecedero de 4.000 con costo 3.000. */
    Product perishable(String barcode, String name) {
        return products.save(new Product(null, barcode, name, new BigDecimal("4000.00"),
                new BigDecimal("3000.00"), true, null, 0, 0, true, null));
    }

    Long batch(Product product, int units, LocalDate expiration) {
        return batches.save(new Batch(null, product.getId(), units, units, expiration,
                Instant.now(clock).minus(5, ChronoUnit.DAYS), new BigDecimal("3000.00"), null, null,
                null)).getId();
    }

    /** Una venta cerrada por día durante 30 días: en promedio se vende 1 unidad diaria. */
    void soldOneUnitPerDay(Product product) {
        // Las ventas viejas salieron de un lote que ya se agotó y venció.
        Long oldBatch = batches.save(new Batch(null, product.getId(), 30, 0, today().minusDays(1),
                Instant.now(clock).minus(40, ChronoUnit.DAYS), new BigDecimal("3000.00"), null, null,
                null)).getId();
        Long cashierId = userId("cajero");
        for (int day = 1; day <= 30; day++) {
            Instant moment = Instant.now(clock).minus(day, ChronoUnit.DAYS).plusSeconds(60);
            Sale sale = Sale.open(cashierId, moment);
            sale.addItem(new SaleItem(null, null, product.getId(), oldBatch, 1,
                    product.getSalePrice(), BigDecimal.ZERO));
            sale.close(moment.plusSeconds(60));
            sales.save(sale);
        }
    }

    // ---------- Cuando (When) ----------

    /** El cajero escanea un código en su caja. */
    void scan(MockHttpSession register, String barcode, int quantity) throws Exception {
        mockMvc.perform(post("/pos/scan").session(register).with(cashier()).with(csrf())
                .param("barcode", barcode).param("quantity", String.valueOf(quantity)));
    }

    /** El cajero termina la venta; devuelve el aviso que ve. */
    Object finishSale(MockHttpSession register) throws Exception {
        return mockMvc.perform(post("/pos/finish").session(register).with(cashier()).with(csrf()))
                .andReturn().getFlashMap().get("message");
    }

    void runDailyReview() throws Exception {
        mockMvc.perform(post("/discounts/review").with(admin()).with(csrf()));
    }

    void decideDiscount(Long batchId, String percent) throws Exception {
        mockMvc.perform(post("/discounts/batches/" + batchId).with(admin()).with(csrf())
                .param("percent", percent));
    }

    // ---------- Entonces (Then) ----------

    Batch batch(Long id) {
        return batches.findById(id).orElseThrow();
    }

    String salesScreen(MockHttpSession register) throws Exception {
        return page(get("/pos").session(register).with(cashier()));
    }

    String adminHome() throws Exception {
        return page(get("/admin").with(admin()));
    }

    String discountsScreen() throws Exception {
        return page(get("/discounts").with(admin()));
    }

    private String page(MockHttpServletRequestBuilder request) throws Exception {
        return mockMvc.perform(request).andReturn().getResponse().getContentAsString();
    }

    private RequestPostProcessor cashier() {
        return TestUsers.as(new AuthenticatedUser(userId("cajero"), "cajero", Role.CASHIER));
    }

    private RequestPostProcessor admin() {
        return TestUsers.as(new AuthenticatedUser(userId("admin"), "admin", Role.ADMIN));
    }

    private Long userId(String username) {
        return users.findByUsername(username).orElseThrow().getId();
    }
}
