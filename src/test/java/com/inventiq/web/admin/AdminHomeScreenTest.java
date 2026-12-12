package com.inventiq.web.admin;

import java.time.Instant;

import static org.hamcrest.Matchers.containsString;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.test.web.servlet.MockMvc;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;
import org.springframework.transaction.annotation.Transactional;

import com.inventiq.domain.model.Alert;
import com.inventiq.domain.model.AlertType;
import com.inventiq.domain.port.AlertRepository;
import com.inventiq.support.TestUsers;

/** Inicio del administrador con H2 (D12): cada alerta muestra su nombre y el botón a su pantalla. */
@SpringBootTest
@AutoConfigureMockMvc
@Transactional
class AdminHomeScreenTest {

    @Autowired
    private MockMvc mockMvc;
    @Autowired
    private AlertRepository alerts;

    @Test
    void eachAlertLeadsToTheScreenWhereItIsFixed() throws Exception {
        alerts.save(Alert.raise(AlertType.EXPIRING_WITHOUT_SALES_HISTORY,
                "Bocadillo vence en 5 días y no tiene ventas", "Batch", 77L, Instant.now()));

        mockMvc.perform(get("/admin").with(TestUsers.admin()))
                .andExpect(status().isOk())
                .andExpect(content().string(containsString("Por vencer sin historial de ventas")))
                .andExpect(content().string(containsString("href=\"/discounts/batches/77\"")))
                .andExpect(content().string(containsString("Decidir descuento")))
                .andExpect(content().string(containsString("Marcar resuelta")));
    }

    @Test
    void anAlertWithoutEntityOnlyOffersToMarkItResolved() throws Exception {
        alerts.save(Alert.raise(AlertType.LOW_STOCK, "Revisa el inventario general", null, null,
                Instant.now()));

        mockMvc.perform(get("/admin").with(TestUsers.admin()))
                .andExpect(status().isOk())
                .andExpect(content().string(containsString("Stock bajo")))
                .andExpect(content().string(containsString("Marcar resuelta")));
    }

    @Test
    void theHomeShowsTheIndicatorsAndTheMenuCountsTheAlerts() throws Exception {
        alerts.save(Alert.raise(AlertType.LOW_STOCK, "Quedan 2 yogures", "Product", 7L, Instant.now()));

        mockMvc.perform(get("/admin").with(TestUsers.admin()))
                .andExpect(status().isOk())
                .andExpect(content().string(containsString("Comprometido esta semana")))
                .andExpect(content().string(containsString("Vendido hoy")))
                .andExpect(content().string(containsString("Presupuesto semanal")))
                .andExpect(content().string(containsString("class=\"contador rojo\"")));
    }
}
