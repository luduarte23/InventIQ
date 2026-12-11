package com.inventiq.web.purchasing;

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
import com.inventiq.domain.model.Supplier;
import com.inventiq.domain.port.ProductRepository;
import com.inventiq.domain.port.PurchaseOrderRepository;
import com.inventiq.domain.port.SupplierRepository;
import com.inventiq.domain.port.UserRepository;
import com.inventiq.support.TestUsers;

/** D11 de punta a punta con H2: un pedido enviado se cancela y sale de recepción. */
@SpringBootTest
@AutoConfigureMockMvc
@Transactional
class OrderCancelScreenTest {

    @Autowired private MockMvc mockMvc;
    @Autowired private UserRepository users;
    @Autowired private SupplierRepository suppliers;
    @Autowired private ProductRepository products;
    @Autowired private PurchaseOrderRepository orders;

    private Long orderId;

    @BeforeEach
    void aSentOrder() {
        Long supplierId = suppliers.save(new Supplier(null, "Proveedor de prueba D11", "+573001112266",
                2, null, null, true)).getId();
        Long productId = products.save(new Product(null, "9990009990031", "Producto de prueba D11",
                new BigDecimal("3000"), new BigDecimal("2000"), false, supplierId, 0, 0, true, null)).getId();
        PurchaseOrder order = PurchaseOrder.draft(supplierId, Instant.now());
        order.addLine(new PurchaseOrderLine(null, null, productId, 10, 0, new BigDecimal("2000"), false));
        order.approve(Instant.now());
        order.markSent(Instant.now());
        orderId = orders.save(order).getId();
    }

    private RequestPostProcessor realAdmin() {
        Long id = users.findByUsername("admin").orElseThrow().getId();
        return TestUsers.as(new AuthenticatedUser(id, "admin", Role.ADMIN));
    }

    @Test
    void aSentOrderOffersToBeCancelled() throws Exception {
        mockMvc.perform(get("/orders/" + orderId).with(TestUsers.admin()))
                .andExpect(content().string(containsString("/orders/" + orderId + "/cancel")))
                .andExpect(content().string(containsString("Cancelar pedido")));
    }

    @Test
    void cancellingTakesTheOrderOutOfReception() throws Exception {
        mockMvc.perform(get("/receiving").with(TestUsers.admin()))
                .andExpect(content().string(containsString("Proveedor de prueba D11")));

        mockMvc.perform(post("/orders/" + orderId + "/cancel").with(realAdmin()).with(csrf()))
                .andExpect(redirectedUrl("/orders/" + orderId));

        assertEquals(OrderStatus.CANCELLED, orders.findById(orderId).orElseThrow().getStatus());
        mockMvc.perform(get("/receiving").with(TestUsers.admin()))
                .andExpect(content().string(not(containsString("Proveedor de prueba D11"))));
        mockMvc.perform(get("/orders/" + orderId).with(TestUsers.admin()))
                .andExpect(content().string(containsString("Este pedido está cancelado")))
                .andExpect(content().string(not(containsString("/orders/" + orderId + "/cancel"))));
    }

    @Test
    void cancellingTwiceShowsTheErrorInsteadOfFailing() throws Exception {
        mockMvc.perform(post("/orders/" + orderId + "/cancel").with(realAdmin()).with(csrf()));

        mockMvc.perform(post("/orders/" + orderId + "/cancel").with(realAdmin()).with(csrf()))
                .andExpect(redirectedUrl("/orders/" + orderId));
        assertEquals(OrderStatus.CANCELLED, orders.findById(orderId).orElseThrow().getStatus());
    }
}