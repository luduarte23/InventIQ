package com.inventiq.application.admin;

import java.time.Clock;
import java.time.Instant;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import org.junit.jupiter.api.Test;

import com.inventiq.domain.model.AuditAction;
import com.inventiq.domain.model.AuditLog;
import com.inventiq.domain.model.Role;
import com.inventiq.domain.model.User;
import com.inventiq.fakes.InMemoryAuditLogRepository;
import com.inventiq.fakes.InMemoryUserRepository;

/** Consulta de la auditoría (D9) con repositorios falsos: sin Spring ni base de datos. */
class AuditQueryServiceImplTest {

    private static final Instant NOW = Instant.parse("2026-12-10T15:00:00Z");
    private static final Clock CLOCK = Clock.fixed(NOW, ZoneId.of("America/Bogota"));

    private final InMemoryAuditLogRepository auditLogs = new InMemoryAuditLogRepository();
    private final InMemoryUserRepository users = new InMemoryUserRepository();
    private final AuditQueryServiceImpl service = new AuditQueryServiceImpl(auditLogs, users, CLOCK);

    private final Long adminId = users.save(new User(null, "admin", "hash", Role.ADMIN, true)).getId();

    private void record(AuditAction action, String entityType, Long entityId, Long actorId) {
        auditLogs.save(AuditLog.of(actorId, action, entityType, entityId, "detalle", NOW));
    }

    @Test
    void withoutFiltersItShowsEveryDecisionNewestFirst() {
        record(AuditAction.DRAFT_ORDER_CREATED, "PurchaseOrder", 1L, null);
        record(AuditAction.ORDER_APPROVED, "PurchaseOrder", 1L, adminId);

        List<AuditEntry> entries = service.recentDecisions(null, null);

        assertEquals(2, entries.size());
        assertEquals(AuditAction.ORDER_APPROVED, entries.get(0).action());
        assertEquals(AuditAction.DRAFT_ORDER_CREATED, entries.get(1).action());
    }

    @Test
    void itFiltersByAction() {
        record(AuditAction.DRAFT_ORDER_CREATED, "PurchaseOrder", 1L, null);
        record(AuditAction.ORDER_APPROVED, "PurchaseOrder", 1L, adminId);

        List<AuditEntry> entries = service.recentDecisions(AuditAction.ORDER_APPROVED, null);

        assertEquals(1, entries.size());
        assertEquals(AuditAction.ORDER_APPROVED, entries.get(0).action());
    }

    @Test
    void itFiltersByEntityTypeAndAnEmptyTypeDoesNotFilter() {
        record(AuditAction.SETTINGS_CHANGED, "Settings", 1L, adminId);
        record(AuditAction.ROP_RECALCULATED, "Product", 7L, null);

        assertEquals(1, service.recentDecisions(null, "Product").size());
        assertEquals(2, service.recentDecisions(null, "").size());
    }

    @Test
    void bothFiltersMustMatch() {
        record(AuditAction.DISCOUNT_APPLIED, "Batch", 3L, null);
        record(AuditAction.STOCK_ADJUSTED, "Batch", 3L, adminId);

        List<AuditEntry> entries = service.recentDecisions(AuditAction.STOCK_ADJUSTED, "Batch");

        assertEquals(1, entries.size());
        assertEquals(AuditAction.STOCK_ADJUSTED, entries.get(0).action());
    }

    @Test
    void theEngineAppearsAsSystemAndTheAdminByName() {
        record(AuditAction.DRAFT_ORDER_CREATED, "PurchaseOrder", 1L, null);
        record(AuditAction.ORDER_APPROVED, "PurchaseOrder", 1L, adminId);

        List<AuditEntry> entries = service.recentDecisions(null, null);

        assertEquals("admin", entries.get(0).actor());
        assertFalse(entries.get(0).bySystem());
        assertEquals("Sistema", entries.get(1).actor());
        assertTrue(entries.get(1).bySystem());
    }

    @Test
    void aUserThatNoLongerExistsAppearsByItsId() {
        record(AuditAction.ORDER_APPROVED, "PurchaseOrder", 1L, 99L);

        assertEquals("Usuario #99", service.recentDecisions(null, null).get(0).actor());
    }

    @Test
    void theDateIsShownInTheLocalTimeOfTheClock() {
        record(AuditAction.ORDER_APPROVED, "PurchaseOrder", 1L, adminId);

        // 15:00 UTC son las 10:00 en Bogotá.
        assertEquals(LocalDateTime.of(2026, 12, 10, 10, 0),
                service.recentDecisions(null, null).get(0).when());
    }

    @Test
    void onlyTheMostRecentDecisionsAreReviewed() {
        for (int i = 0; i < AuditQueryService.MAX_ENTRIES + 5; i++) {
            record(AuditAction.ROP_RECALCULATED, "Product", (long) i, null);
        }

        assertEquals(AuditQueryService.MAX_ENTRIES, service.recentDecisions(null, null).size());
    }

    @Test
    void theEntityTypeFilterOffersEachTypeOnceInOrder() {
        record(AuditAction.ROP_RECALCULATED, "Product", 1L, null);
        record(AuditAction.ORDER_APPROVED, "PurchaseOrder", 1L, adminId);
        record(AuditAction.ROP_RECALCULATED, "Product", 2L, null);

        assertEquals(List.of("Product", "PurchaseOrder"), service.entityTypes());
    }

    @Test
    void everyActionAndKnownEntityHasASpanishName() {
        for (AuditAction action : AuditAction.values()) {
            assertFalse(AuditEntry.labelOf(action).contains("_"), action + " no tiene nombre");
        }
        assertEquals("Pedido", AuditEntry.entityLabelOf("PurchaseOrder"));
        assertEquals("Producto", AuditEntry.entityLabelOf("Product"));
        assertEquals("Lote", AuditEntry.entityLabelOf("Batch"));
        assertEquals("Parámetros", AuditEntry.entityLabelOf("Settings"));
        assertEquals("Otra", AuditEntry.entityLabelOf("Otra"));
    }

    @Test
    void theEntityNameHasItsNumberExceptForTheSettings() {
        record(AuditAction.ORDER_APPROVED, "PurchaseOrder", 4L, adminId);
        record(AuditAction.SETTINGS_CHANGED, "Settings", 1L, adminId);

        List<AuditEntry> entries = service.recentDecisions(null, null);

        assertEquals("Parámetros", entries.get(0).entityName());
        assertEquals("Pedido #4", entries.get(1).entityName());
    }
}