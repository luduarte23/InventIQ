package com.inventiq.application.purchasing;

import java.math.BigDecimal;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneId;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import org.junit.jupiter.api.Test;

import com.inventiq.domain.model.PurchaseOrder;
import com.inventiq.domain.model.PurchaseOrderLine;
import com.inventiq.domain.model.Settings;
import com.inventiq.domain.model.Supplier;
import com.inventiq.domain.port.NotificationResult;
import com.inventiq.fakes.InMemoryAlertRepository;
import com.inventiq.fakes.InMemoryAuditLogRepository;
import com.inventiq.fakes.InMemoryBatchRepository;
import com.inventiq.fakes.InMemoryProductRepository;
import com.inventiq.fakes.InMemoryPurchaseOrderRepository;
import com.inventiq.fakes.InMemorySettingsRepository;
import com.inventiq.fakes.InMemorySupplierRepository;

/** D13, NFR-02: los borradores que el inicio ofrece aprobar. Sin Spring ni base de datos. */
class PendingDraftsTest {

    private static final Instant NOW = Instant.parse("2026-12-10T15:00:00Z");
    private static final Clock CLOCK = Clock.fixed(NOW, ZoneId.of("America/Bogota"));

    private final InMemoryPurchaseOrderRepository orders = new InMemoryPurchaseOrderRepository();
    private final InMemorySupplierRepository suppliers = new InMemorySupplierRepository();
    private final InMemoryAlertRepository alerts = new InMemoryAlertRepository();
    private final PurchasingServiceImpl service = new PurchasingServiceImpl(
            new InMemorySettingsRepository(Settings.withDefaults(new BigDecimal("500000"), "+573001234567")),
            new InMemoryBatchRepository(), orders, new InMemoryProductRepository(), suppliers,
            (number, body) -> NotificationResult.ok("SM1"), new DatabaseAlertService(alerts, CLOCK), alerts,
            new DatabaseAuditRecorder(new InMemoryAuditLogRepository(), CLOCK), CLOCK);

    {
        suppliers.add(new Supplier(1L, "Alpina", "+573005550001", 3, null, null, true));
        suppliers.add(new Supplier(2L, "Postobón", "+573005550002", 2, null, null, true));
    }

    private PurchaseOrder draft(Long supplierId, Instant createdAt) {
        PurchaseOrder order = PurchaseOrder.draft(supplierId, createdAt);
        order.addLine(new PurchaseOrderLine(null, null, 7L, 10, 0, new BigDecimal("2100"), false));
        return orders.save(order);
    }

    @Test
    void draftsWithSupplierAreListedOldestFirstWithTheirSupplierAndTotal() {
        PurchaseOrder newer = draft(1L, NOW);
        PurchaseOrder older = draft(2L, NOW.minusSeconds(3600));

        List<PendingDraft> drafts = service.pendingDrafts();

        assertEquals(List.of(older.getId(), newer.getId()), drafts.stream().map(PendingDraft::orderId).toList());
        assertEquals("Postobón", drafts.get(0).supplierName());
        assertEquals(1, drafts.get(0).productCount());
        assertEquals(new BigDecimal("21000.00"), drafts.get(0).totalCost());
        assertFalse(drafts.get(0).needsBudgetDecision());
    }

    @Test
    void approvedOrdersAndDraftsWithoutSupplierAreLeftOut() {
        PurchaseOrder approved = draft(1L, NOW);
        approved.approve(NOW);
        orders.save(approved);
        draft(null, NOW);

        assertTrue(service.pendingDrafts().isEmpty());
    }

    @Test
    void aDraftOverWhatIsLeftOfTheWeekIsMarkedForADecision() {
        // Presupuesto de 500.000: se aprobaron 489.500 esta semana y quedan 10.500.
        PurchaseOrder spent = PurchaseOrder.draft(2L, NOW);
        spent.addLine(new PurchaseOrderLine(null, null, 8L, 1, 0, new BigDecimal("489500"), false));
        spent.approve(NOW);
        orders.save(spent);
        draft(1L, NOW);

        PendingDraft pending = service.pendingDrafts().get(0);
        assertTrue(pending.needsBudgetDecision());
        assertFalse(pending.belowMinimum());
    }

    @Test
    void aDraftBelowTheSupplierMinimumIsMarked() {
        suppliers.add(new Supplier(3L, "Bavaria", "+573005550003", 2, new BigDecimal("50000"), null, true));
        draft(3L, NOW);

        assertTrue(service.pendingDrafts().get(0).belowMinimum());
    }
}