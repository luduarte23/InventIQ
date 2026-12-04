package com.inventiq.web.pricing;

import static org.hamcrest.Matchers.containsString;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.flash;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.redirectedUrl;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.view;

import com.inventiq.application.security.AuthenticatedUser;
import com.inventiq.domain.model.Batch;
import com.inventiq.domain.model.Product;
import com.inventiq.domain.model.Role;
import com.inventiq.domain.port.BatchRepository;
import com.inventiq.domain.port.ProductRepository;
import com.inventiq.domain.port.UserRepository;
import com.inventiq.support.TestUsers;
import java.math.BigDecimal;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.RequestPostProcessor;
import org.springframework.transaction.annotation.Transactional;

/** Pantalla de vencimientos (B14) de punta a punta, con un lote sin historial de ventas. */
@SpringBootTest
@AutoConfigureMockMvc
@Transactional
class DiscountScreenTest {

    @Autowired private MockMvc mockMvc;
    @Autowired private UserRepository users;
    @Autowired private ProductRepository products;
    @Autowired private BatchRepository batches;
    @Autowired private Clock clock;

    private Long productId;
    private Long batchId;

    @BeforeEach
    void setUp() {
        productId = products.save(new Product(null, "9990007778889", "Bocadillo de prueba B14",
                new BigDecimal("4000.00"), new BigDecimal("3000.00"), true, null, 0, 0, true, null)).getId();
        batchId = newBatch(LocalDate.now(clock).plusDays(10));
    }

    @Test
    void theListShowsTheBatchThatNeedsADecision() throws Exception {
        mockMvc.perform(get("/discounts").with(realAdmin()))
                .andExpect(status().isOk())
                .andExpect(view().name("discounts/list"))
                .andExpect(content().string(containsString("Bocadillo de prueba B14")))
                .andExpect(content().string(containsString("Sin historial")))
                .andExpect(content().string(containsString("1 lote necesita tu decisión")))
                .andExpect(content().string(containsString("/discounts/batches/" + batchId)));
    }

    @Test
    void theReviewCanBeLaunchedByHandAndTheAlertReachesTheAdminHome() throws Exception {
        mockMvc.perform(post("/discounts/review").with(realAdmin()).with(csrf()))
                .andExpect(redirectedUrl("/discounts"))
                .andExpect(flash().attribute("message", "Revisión terminada: 0 lotes cambiaron de descuento."));

        mockMvc.perform(get("/admin").with(realAdmin()))
                .andExpect(content().string(containsString("El lote " + batchId + " de Bocadillo de prueba B14")));
    }

    @Test
    void theAdministratorSetsADiscount() throws Exception {
        mockMvc.perform(post("/discounts/batches/" + batchId).param("percent", "12.5")
                        .with(realAdmin()).with(csrf()))
                .andExpect(redirectedUrl("/discounts"))
                .andExpect(flash().attribute("message", "Descuento del lote " + batchId + " guardado."));

        assertEquals(new BigDecimal("12.50"), batch().getDiscountPercent());
        mockMvc.perform(get("/discounts/batches/" + batchId).with(realAdmin()))
                .andExpect(status().isOk())
                .andExpect(content().string(containsString("12.5 % (Manual)")))
                .andExpect(content().string(containsString("$ 3500.00")))
                .andExpect(content().string(containsString("Volver a automático")));
    }

    @Test
    void theAdministratorContinuesWithoutADiscount() throws Exception {
        mockMvc.perform(post("/discounts/batches/" + batchId).param("percent", "0")
                        .with(realAdmin()).with(csrf()))
                .andExpect(flash().attribute("message", "El lote " + batchId + " sigue sin descuento."));

        assertTrue(batch().isManualDiscount());
    }

    @Test
    void theAdministratorGoesBackToTheAutomaticDiscount() throws Exception {
        mockMvc.perform(post("/discounts/batches/" + batchId).param("percent", "10")
                .with(realAdmin()).with(csrf()));

        mockMvc.perform(post("/discounts/batches/" + batchId + "/automatic").with(realAdmin()).with(csrf()))
                .andExpect(redirectedUrl("/discounts"));

        assertFalse(batch().isManualDiscount());
    }

    @Test
    void aPercentageOutOfRangeOrThatIsNotANumberShowsTheError() throws Exception {
        for (String percent : new String[] {"150", "-1", "mucho", ""}) {
            mockMvc.perform(post("/discounts/batches/" + batchId).param("percent", percent)
                            .with(realAdmin()).with(csrf()))
                    .andExpect(redirectedUrl("/discounts/batches/" + batchId))
                    .andExpect(flash().attribute("error", "El descuento debe ser un número entre 0 y 100"));
        }
        assertFalse(batch().isManualDiscount());
    }

    @Test
    void aDiscountBelowCostIsAllowedByHandButTheScreenWarns() throws Exception {
        mockMvc.perform(post("/discounts/batches/" + batchId).param("percent", "40")
                .with(realAdmin()).with(csrf()));

        mockMvc.perform(get("/discounts/batches/" + batchId).with(realAdmin()))
                .andExpect(content().string(containsString("por debajo de su costo")));
    }

    @Test
    void anUnknownOrExpiredBatchGoesBackToTheListWithTheReason() throws Exception {
        Long expired = newBatch(LocalDate.now(clock).minusDays(1));

        mockMvc.perform(get("/discounts/batches/999999").with(realAdmin()))
                .andExpect(redirectedUrl("/discounts"))
                .andExpect(flash().attribute("error", "El lote 999999 no existe"));
        mockMvc.perform(get("/discounts/batches/" + expired).with(realAdmin()))
                .andExpect(redirectedUrl("/discounts"));
        mockMvc.perform(post("/discounts/batches/" + expired).param("percent", "10")
                        .with(realAdmin()).with(csrf()))
                .andExpect(flash().attribute("error", "El lote " + expired + " ya venció: no se puede vender"));
    }

    @Test
    void theBatchInTheStockScreenLinksToItsDiscount() throws Exception {
        mockMvc.perform(get("/stock/" + productId).with(realAdmin()))
                .andExpect(status().isOk())
                .andExpect(content().string(containsString("href=\"/discounts/batches/" + batchId + "\"")));
    }

    @Test
    void theMenuShowsTheScreenOnlyToTheAdministrator() throws Exception {
        mockMvc.perform(get("/pos").with(TestUsers.admin()))
                .andExpect(content().string(containsString("href=\"/discounts\"")));
        String cashierMenu = mockMvc.perform(get("/pos").with(TestUsers.cashier()))
                .andReturn().getResponse().getContentAsString();
        assertFalse(cashierMenu.contains("href=\"/discounts\""));
    }

    private Long newBatch(LocalDate expiration) {
        return batches.save(new Batch(null, productId, 15, 15, expiration, Instant.now(clock),
                new BigDecimal("3000.00"), null, null, null)).getId();
    }

    private Batch batch() {
        return batches.findById(batchId).orElseThrow();
    }

    /** El administrador real: la auditoría exige un usuario que exista en la tabla users. */
    private RequestPostProcessor realAdmin() {
        Long id = users.findByUsername("admin").orElseThrow().getId();
        return TestUsers.as(new AuthenticatedUser(id, "admin", Role.ADMIN));
    }
}
