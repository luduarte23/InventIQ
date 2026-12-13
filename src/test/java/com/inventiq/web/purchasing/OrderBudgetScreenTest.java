package com.inventiq.web.purchasing;

import java.math.BigDecimal;
import java.time.Instant;

import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.not;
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
import com.inventiq.domain.model.Alert;
import com.inventiq.domain.model.AlertType;
import com.inventiq.domain.model.OrderStatus;
import com.inventiq.domain.model.Product;
import com.inventiq.domain.model.PurchaseOrder;
import com.inventiq.domain.model.PurchaseOrderLine;
import com.inventiq.domain.model.Role;
import com.inventiq.domain.model.Supplier;
import com.inventiq.domain.port.AlertRepository;
import com.inventiq.domain.port.ProductRepository;
import com.inventiq.domain.port.PurchaseOrderRepository;
import com.inventiq.domain.port.SupplierRepository;
import com.inventiq.domain.port.UserRepository;
import com.inventiq.support.TestUsers;

/**
 * D10, HU-02 esc. 2 de punta a punta con H2: el pedido bajo el mínimo sin presupuesto ofrece
 * "Continuar con el borrador" o "Aplazar al siguiente periodo". Usa el "admin" real porque se audita.
 */
@SpringBootTest
@AutoConfigureMockMvc
@Transactional
class OrderBudgetScreenTest {

    @Autowired private MockMvc mockMvc;
    @Autowired private UserRepository users;
    @Autowired private SupplierRepository suppliers;
    @Autowired private ProductRepository products;
    @Autowired private PurchaseOrderRepository orders;
    @Autowired private AlertRepository alerts;

    private Long orderId;
    private Alert alert;

    @BeforeEach
    void aDraftBelowTheMinimumWithoutBudget() {
        Long supplierId = suppliers.save(new Supplier(null, "Proveedor de prueba D10", "+573001112255",
                2, null, null, true)).getId();
        Long productId = products.save(new Product(null, "9990009990021", "Producto de prueba D10",
                new BigDecimal("3000"), new BigDecimal("2000"), false, supplierId, 0, 0, true, null)).getId();
        PurchaseOrder draft = PurchaseOrder.draft(supplierId, Instant.now());
        draft.addLine(new PurchaseOrderLine(null, null, productId, 10, 0, new BigDecimal("2000"), false));
        orderId = orders.save(draft).getId();
        alert = alerts.save(Alert.raise(AlertType.ORDER_BELOW_MOQ_NO_BUDGET,
                "El pedido no llega al mínimo y el presupuesto no alcanza", "PurchaseOrder", orderId,
                Instant.now()));
    }

    private RequestPostProcessor realAdmin() {
        Long id = users.findByUsername("admin").orElseThrow().getId();
        return TestUsers.as(new AuthenticatedUser(id, "admin", Role.ADMIN));
    }

    @Test
    void theOrderOffersToApproveAnywayOrDefer() throws Exception {
        // Presupuesto 0 en la base de pruebas: el pedido de 20.000 se pasa, pero llega al mínimo.
        mockMvc.perform(get("/orders/" + orderId).with(TestUsers.admin()))
                .andExpect(content().string(containsString("Decidir el pedido")))
                .andExpect(content().string(containsString("Aprobar igual")))
                .andExpect(content().string(containsString("Aplazar al siguiente periodo")))
                .andExpect(content().string(containsString("/orders/" + orderId + "/approve")));
    }

    @Test
    void deferringKeepsTheDraftAndClosesTheAlert() throws Exception {
        mockMvc.perform(post("/orders/" + orderId + "/defer").with(realAdmin()).with(csrf()))
                .andExpect(redirectedUrl("/orders/" + orderId));

        PurchaseOrder deferred = orders.findById(orderId).orElseThrow();
        assertEquals(OrderStatus.DRAFT, deferred.getStatus());
        assertTrue(deferred.isDeferredByBudget());
        assertTrue(alerts.findById(alert.getId()).orElseThrow().isResolved());
        mockMvc.perform(get("/orders/" + orderId).with(TestUsers.admin()))
                .andExpect(content().string(containsString("Este pedido está aplazado")))
                .andExpect(content().string(containsString("Aprobar igual")));
        // Este proveedor no pide mínimo: abrir el pedido de nuevo no crea otra alerta.
        assertTrue(alerts.findUnresolved().stream().noneMatch(a -> a.isAbout("PurchaseOrder", orderId)));
    }

    @Test
    void continuingApprovesTheOrderAndClosesTheAlert() throws Exception {
        mockMvc.perform(post("/orders/" + orderId + "/continue").with(realAdmin()).with(csrf()))
                .andExpect(redirectedUrl("/orders/" + orderId));

        assertEquals(OrderStatus.APPROVED, orders.findById(orderId).orElseThrow().getStatus());
        assertTrue(alerts.findById(alert.getId()).orElseThrow().isResolved());
        mockMvc.perform(get("/orders/" + orderId).with(TestUsers.admin()))
                .andExpect(content().string(containsString("Enviar al proveedor")))
                .andExpect(content().string(not(containsString("Decidir el pedido"))));
    }
}