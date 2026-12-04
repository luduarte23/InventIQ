package com.inventiq.web.pos;

import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.not;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.redirectedUrl;

import com.inventiq.application.security.AuthenticatedUser;
import com.inventiq.domain.model.Batch;
import com.inventiq.domain.model.Product;
import com.inventiq.domain.model.Role;
import com.inventiq.domain.port.BatchRepository;
import com.inventiq.domain.port.ProductRepository;
import com.inventiq.domain.port.UserRepository;
import com.inventiq.support.TestUsers;
import java.math.BigDecimal;
import java.time.Instant;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.mock.web.MockHttpSession;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.RequestPostProcessor;
import org.springframework.transaction.annotation.Transactional;

/** Venta de un lote con 20 % de descuento vista en la pantalla del cajero (B15, FR-07). */
@SpringBootTest
@AutoConfigureMockMvc
@Transactional
class PosDiscountScreenTest {

    private static final String BARCODE = "9990001112223";

    @Autowired private MockMvc mockMvc;
    @Autowired private ProductRepository products;
    @Autowired private BatchRepository batches;
    @Autowired private UserRepository users;

    private final MockHttpSession session = new MockHttpSession();
    private Long productId;

    @BeforeEach
    void setUp() {
        productId = products.save(new Product(null, BARCODE, "Yogur con descuento", new BigDecimal("4000.00"),
                new BigDecimal("3000.00"), true, null, 0, 0, true, null)).getId();
    }

    @Test
    void theCashierSeesTheListPriceTheDiscountAndThePriceCharged() throws Exception {
        newBatch("20.00");

        scan();

        mockMvc.perform(get("/pos").session(session).with(realCashier()))
                .andExpect(content().string(containsString("$ 4000.00")))
                .andExpect(content().string(containsString("20 %")))
                .andExpect(content().string(containsString("$ 3200.00")))
                .andExpect(content().string(containsString("Total: $ 3200.00")));
    }

    @Test
    void aBatchWithoutDiscountIsChargedAtListPrice() throws Exception {
        newBatch("0.00");

        scan();

        mockMvc.perform(get("/pos").session(session).with(realCashier()))
                .andExpect(content().string(containsString("Total: $ 4000.00")))
                .andExpect(content().string(not(containsString("resaltada"))));
    }

    private void scan() throws Exception {
        mockMvc.perform(post("/pos/scan").session(session).with(realCashier()).with(csrf())
                        .param("barcode", BARCODE).param("quantity", "1"))
                .andExpect(redirectedUrl("/pos"));
    }

    private void newBatch(String discount) {
        batches.save(new Batch(null, productId, 5, 5, null, Instant.parse("2026-11-01T15:00:00Z"),
                new BigDecimal("3000"), new BigDecimal(discount), null, null));
    }

    private RequestPostProcessor realCashier() {
        Long id = users.findByUsername("cajero").orElseThrow().getId();
        return TestUsers.as(new AuthenticatedUser(id, "cajero", Role.CASHIER));
    }
}
