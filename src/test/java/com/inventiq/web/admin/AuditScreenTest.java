package com.inventiq.web.admin;

import java.time.Instant;

import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.not;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.test.web.servlet.MockMvc;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.view;
import org.springframework.transaction.annotation.Transactional;

import com.inventiq.domain.model.AuditAction;
import com.inventiq.domain.model.AuditLog;
import com.inventiq.domain.port.AuditLogRepository;
import com.inventiq.domain.port.UserRepository;
import com.inventiq.support.TestUsers;

/**
 * Pantalla de auditoría (D9, FR-11) de punta a punta con H2. Los registros usan el usuario
 * "admin" real porque la tabla exige que quien decide exista.
 */
@SpringBootTest
@AutoConfigureMockMvc
@Transactional
class AuditScreenTest {

    @Autowired
    private MockMvc mockMvc;
    @Autowired
    private AuditLogRepository auditLogs;
    @Autowired
    private UserRepository users;

    @BeforeEach
    void someDecisions() {
        Long adminId = users.findByUsername("admin").orElseThrow().getId();
        Instant now = Instant.now();
        auditLogs.save(AuditLog.of(null, AuditAction.DRAFT_ORDER_CREATED, "PurchaseOrder", 41L,
                "2 productos, total 30000.00", now.minusSeconds(60)));
        auditLogs.save(AuditLog.of(adminId, AuditAction.ORDER_APPROVED, "PurchaseOrder", 41L,
                "2 productos por $ 30000.00", now));
    }

    @Test
    void itShowsTheDecisionsWithWhoTookThemAndALinkToTheOrder() throws Exception {
        mockMvc.perform(get("/audit").with(TestUsers.admin()))
                .andExpect(status().isOk())
                .andExpect(view().name("audit/list"))
                .andExpect(content().string(containsString("Pedido aprobado")))
                .andExpect(content().string(containsString("Borrador de pedido creado")))
                .andExpect(content().string(containsString("Sistema")))
                .andExpect(content().string(containsString("href=\"/orders/41\"")))
                .andExpect(content().string(containsString("2 productos por $ 30000.00")));
    }

    @Test
    void theActionFilterLeavesOnlyThatAction() throws Exception {
        mockMvc.perform(get("/audit").param("action", "ORDER_APPROVED").param("entityType", "")
                        .with(TestUsers.admin()))
                .andExpect(status().isOk())
                .andExpect(content().string(containsString("2 productos por $ 30000.00")))
                .andExpect(content().string(not(containsString("2 productos, total 30000.00"))));
    }

    @Test
    void aFilterWithoutResultsSaysSo() throws Exception {
        mockMvc.perform(get("/audit").param("entityType", "Settings").with(TestUsers.admin()))
                .andExpect(status().isOk())
                .andExpect(content().string(containsString("No hay decisiones registradas")));
    }

    @Test
    void theMenuHasTheAuditLink() throws Exception {
        mockMvc.perform(get("/admin").with(TestUsers.admin()))
                .andExpect(content().string(containsString("href=\"/audit\"")));
    }
}