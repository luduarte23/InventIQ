package com.inventiq.web.admin;

import java.math.BigDecimal;
import java.time.Instant;

import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.not;
import static org.junit.jupiter.api.Assertions.assertEquals;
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
import com.inventiq.domain.model.OrderStatus;
import com.inventiq.domain.model.Product;
import com.inventiq.domain.model.PurchaseOrder;
import com.inventiq.domain.model.PurchaseOrderLine;
import com.inventiq.domain.model.Role;
import com.inventiq.domain.model.Settings;
import com.inventiq.domain.model.Supplier;
import com.inventiq.domain.port.ProductRepository;
import com.inventiq.domain.port.SettingsRepository;
import com.inventiq.domain.port.PurchaseOrderRepository;
import com.inventiq.domain.port.SupplierRepository;
import com.inventiq.domain.port.UserRepository;
import com.inventiq.support.TestUsers;

/**
 * NFR-02 medido (D13): desde el inicio del administrador, aprobar un borrador es 1 clic
 * (meta: 3 o menos). Cada request de la prueba es lo que pasa con un clic en la pantalla.
 */
@SpringBootTest
@AutoConfigureMockMvc
@Transactional
class Nfr02ApprovalClicksTest {

    @Autowired private MockMvc mockMvc;
    @Autowired private UserRepository users;
    @Autowired private SupplierRepository suppliers;
    @Autowired private ProductRepository products;
    @Autowired private PurchaseOrderRepository orders;
    @Autowired private SettingsRepository settings;

    private Long orderId;

    @BeforeEach
    void aDraftWaitingForApproval() {
        // Con presupuesto: el borrador de 20.000 cabe en lo que queda de la semana.
        Settings config = settings.get();
        config.changeWeeklyBudget(new BigDecimal("500000"));
        settings.save(config);
        Long supplierId = suppliers.save(new Supplier(null, "Proveedor de prueba D13", "+573001112277",
                2, null, null, true)).getId();
        Long productId = products.save(new Product(null, "9990009990041", "Producto de prueba D13",
                new BigDecimal("3000"), new BigDecimal("2000"), false, supplierId, 0, 0, true, null)).getId();
        PurchaseOrder draft = PurchaseOrder.draft(supplierId, Instant.now());
        draft.addLine(new PurchaseOrderLine(null, null, productId, 10, 0, new BigDecimal("2000"), false));
        orderId = orders.save(draft).getId();
    }

    private RequestPostProcessor realAdmin() {
        Long id = users.findByUsername("admin").orElseThrow().getId();
        return TestUsers.as(new AuthenticatedUser(id, "admin", Role.ADMIN));
    }

    @Test
    void approvingADraftFromTheAdminHomeTakesOneClick() throws Exception {
        // Al entrar, el inicio ya lista el borrador con su botón "Aprobar" (0 clics).
        mockMvc.perform(get("/admin").with(TestUsers.admin()))
                .andExpect(content().string(containsString("Borradores por aprobar")))
                .andExpect(content().string(containsString("Proveedor de prueba D13")))
                .andExpect(content().string(containsString("/orders/" + orderId + "/approve")));

        // Clic 1: "Aprobar". Vuelve al inicio con el aviso.
        mockMvc.perform(post("/orders/" + orderId + "/approve").param("back", "/admin")
                        .with(realAdmin()).with(csrf()))
                .andExpect(redirectedUrl("/admin"));

        assertEquals(OrderStatus.APPROVED, orders.findById(orderId).orElseThrow().getStatus());
    }

    @Test
    void theApprovedDraftLeavesTheList() throws Exception {
        mockMvc.perform(post("/orders/" + orderId + "/approve").param("back", "/admin")
                .with(realAdmin()).with(csrf()));

        mockMvc.perform(get("/admin").with(TestUsers.admin()))
                .andExpect(content().string(not(
                        containsString("/orders/" + orderId + "/approve"))));
    }

    @Test
    void aDraftOverTheBudgetCanBeApprovedAnywayOrDecided() throws Exception {
        // Solo quedan 10.000 en la semana y el borrador va en 20.000.
        Settings config = settings.get();
        config.changeWeeklyBudget(new BigDecimal("10000"));
        settings.save(config);

        mockMvc.perform(get("/admin").with(TestUsers.admin()))
                .andExpect(content().string(containsString("Decidir")))
                .andExpect(content().string(containsString("Aprobar igual")))
                .andExpect(content().string(containsString("/orders/" + orderId + "/approve")));
    }

    @Test
    void anUnexpectedReturnAddressFallsBackToTheOrders() throws Exception {
        mockMvc.perform(post("/orders/" + orderId + "/approve").param("back", "https://otro-sitio.com")
                        .with(realAdmin()).with(csrf()))
                .andExpect(redirectedUrl("/orders"));
    }
}