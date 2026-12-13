package com.inventiq.application.purchasing;

import java.math.BigDecimal;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneId;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import org.junit.jupiter.api.Test;

import com.inventiq.domain.model.Alert;
import com.inventiq.domain.model.AlertType;
import com.inventiq.domain.model.AuditAction;
import com.inventiq.domain.model.AuditLog;
import com.inventiq.domain.model.OrderStatus;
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

/**
 * D10, HU-02 esc. 2: el borrador que no cabe en el presupuesto o no llega al mínimo se
 * continúa o se aplaza. Repositorios falsos y reloj fijo: sin Spring ni base de datos.
 */
class OrderBudgetDecisionTest {

    private static final Instant NOW = Instant.parse("2026-12-10T15:00:00Z");
    private static final Clock CLOCK = Clock.fixed(NOW, ZoneId.of("America/Bogota"));
    private static final Long ADMIN = 1L;

    private final InMemoryPurchaseOrderRepository orders = new InMemoryPurchaseOrderRepository();
    private final InMemorySupplierRepository suppliers = new InMemorySupplierRepository();
    private final InMemoryAlertRepository alerts = new InMemoryAlertRepository();
    private final InMemoryAuditLogRepository auditLogs = new InMemoryAuditLogRepository();
    private final PurchasingServiceImpl service = new PurchasingServiceImpl(
            new InMemorySettingsRepository(Settings.withDefaults(new BigDecimal("500000"), "+573001234567")),
            new InMemoryBatchRepository(), orders, new InMemoryProductRepository(), suppliers,
            (number, body) -> NotificationResult.ok("SM1"), new DatabaseAlertService(alerts, CLOCK),
            alerts, new DatabaseAuditRecorder(auditLogs, CLOCK), CLOCK);

    /** Borrador de Café Premium (proveedor 6) por $ 450.000: no llega a su mínimo de $ 600.000. */
    private PurchaseOrder draft() {
        suppliers.add(new Supplier(6L, "Café Premium", "+573005550006", 5,
                new BigDecimal("600000"), null, true));
        PurchaseOrder order = PurchaseOrder.draft(6L, NOW);
        order.addLine(new PurchaseOrderLine(null, null, 60L, 30, 0, new BigDecimal("15000"), false));
        return orders.save(order);
    }

    /** Borrador de $ 450.000 de un proveedor sin pedido mínimo (proveedor 7). */
    private PurchaseOrder draftWithoutMinimum() {
        suppliers.add(new Supplier(7L, "Alpina", "+573005550007", 3, null, null, true));
        PurchaseOrder order = PurchaseOrder.draft(7L, NOW);
        order.addLine(new PurchaseOrderLine(null, null, 61L, 30, 0, new BigDecimal("15000"), false));
        return orders.save(order);
    }

    private Alert moqAlertFor(PurchaseOrder order) {
        return alerts.save(Alert.raise(AlertType.ORDER_BELOW_MOQ_NO_BUDGET, "No llega al mínimo",
                "PurchaseOrder", order.getId(), NOW));
    }

    // ---------- ¿Hay que decidir? ----------

    @Test
    void aDraftWithTheBelowMinimumAlertNeedsADecision() {
        PurchaseOrder order = draft();
        moqAlertFor(order);

        assertTrue(service.needsBudgetDecision(order.getId()));
    }

    @Test
    void aDraftDeferredByTheBudgetNeedsADecision() {
        PurchaseOrder order = draft();
        order.deferByBudget();
        orders.save(order);

        assertTrue(service.needsBudgetDecision(order.getId()));
    }

    @Test
    void aNormalDraftOrAnApprovedOrderNeedsNoDecision() {
        PurchaseOrder normal = draftWithoutMinimum();
        PurchaseOrder approved = draft();
        moqAlertFor(approved);
        // Aprobado la semana pasada: no gasta el presupuesto de esta semana.
        approved.approve(NOW.minus(Duration.ofDays(7)));
        orders.save(approved);
        alerts.save(Alert.raise(AlertType.NOTIFICATION_FAILED, "Otro tipo", "PurchaseOrder",
                normal.getId(), NOW));

        assertFalse(service.needsBudgetDecision(normal.getId()));
        assertFalse(service.needsBudgetDecision(approved.getId()));
    }

    @Test
    void aDraftThatDoesNotFitWhatIsLeftOfTheWeekIsMarkedButCanStillBeApproved() {
        // Presupuesto de 500.000: se aprobó uno de 450.000 hoy, quedan 50.000.
        PurchaseOrder spent = draftWithoutMinimum();
        spent.approve(NOW);
        orders.save(spent);
        PurchaseOrder next = draftWithoutMinimum();

        assertTrue(service.isOverBudget(next.getId()));
        assertTrue(service.needsBudgetDecision(next.getId()));
        assertEquals(0, new BigDecimal("50000").compareTo(service.remainingWeeklyBudget()));

        // El presupuesto es una guía: el administrador lo aprueba igual y queda en la auditoría.
        PurchaseOrder approved = service.approveOrder(next.getId(), ADMIN);

        assertEquals(OrderStatus.APPROVED, approved.getStatus());
        assertFalse(approved.isDeferredByBudget());
        assertTrue(auditLogs.all().get(auditLogs.all().size() - 1).details().contains("fuera del presupuesto"));
    }

    @Test
    void aDraftThatFitsIsNotOverBudget() {
        PurchaseOrder order = draftWithoutMinimum();

        assertFalse(service.isOverBudget(order.getId()));
        assertFalse(service.isBelowMinimum(order.getId()));
    }

    @Test
    void aDraftBelowTheSupplierMinimumCannotBeApprovedDirectly() {
        // Café Premium pide $ 600.000 y el borrador va en $ 450.000 (cabe en el presupuesto).
        PurchaseOrder order = draft();

        assertTrue(service.isBelowMinimum(order.getId()));
        assertTrue(service.needsBudgetDecision(order.getId()));
        IllegalStateException error = assertThrows(IllegalStateException.class,
                () -> service.approveOrder(order.getId(), ADMIN));
        assertTrue(error.getMessage().contains("no llega al mínimo"));
        assertEquals(OrderStatus.DRAFT, orders.findById(order.getId()).orElseThrow().getStatus());
    }

    @Test
    void raisingTheBudgetClosesTheAlertAndTheDeferralThatNoLongerApply() {
        // Presupuesto de 500.000: llegar al mínimo de Café (600.000) no alcanza; el otro está aplazado.
        PurchaseOrder cafe = draft();
        Alert alert = moqAlertFor(cafe);
        PurchaseOrder deferred = draftWithoutMinimum();
        deferred.deferByBudget();
        orders.save(deferred);
        PurchaseOrder lowered = draftWithoutMinimum();

        service.updateSettings(Settings.withDefaults(new BigDecimal("700000"), "+573001234567"), ADMIN);

        assertTrue(alerts.findById(alert.getId()).orElseThrow().isResolved());
        assertFalse(orders.findById(deferred.getId()).orElseThrow().isDeferredByBudget());
        assertFalse(service.isOverBudget(lowered.getId()));
    }

    @Test
    void aBudgetThatStillDoesNotReachTheMinimumKeepsTheAlert() {
        PurchaseOrder cafe = draft();
        Alert alert = moqAlertFor(cafe);

        service.updateSettings(Settings.withDefaults(new BigDecimal("550000"), "+573001234567"), ADMIN);

        assertFalse(alerts.findById(alert.getId()).orElseThrow().isResolved());
    }

    @Test
    void aDraftBelowTheMinimumInUnitsIsAlsoBlocked() {
        suppliers.add(new Supplier(8L, "Postobón", "+573005550008", 2, null, 50, true));
        PurchaseOrder order = PurchaseOrder.draft(8L, NOW);
        order.addLine(new PurchaseOrderLine(null, null, 62L, 10, 0, new BigDecimal("1000"), false));
        Long id = orders.save(order).getId();

        assertTrue(service.isBelowMinimum(id));
        assertThrows(IllegalStateException.class, () -> service.approveOrder(id, ADMIN));
    }

    @Test
    void aDraftWithoutSupplierNeedsNoBudgetDecision() {
        PurchaseOrder noSupplier = PurchaseOrder.draft(null, NOW);
        noSupplier.deferByBudget();
        Long id = orders.save(noSupplier).getId();

        assertFalse(service.needsBudgetDecision(id));
    }

    // ---------- Continuar con el borrador ----------

    @Test
    void continuingApprovesTheDraftAuditsItAndClosesItsAlert() {
        PurchaseOrder order = draftWithoutMinimum();
        order.deferByBudget();
        orders.save(order);
        Alert alert = moqAlertFor(order);

        PurchaseOrder continued = service.continueDespiteBudget(order.getId(), ADMIN);

        assertEquals(OrderStatus.APPROVED, continued.getStatus());
        assertFalse(continued.isDeferredByBudget());
        assertTrue(alert.isResolved());
        AuditLog entry = onlyAuditEntry();
        assertEquals(AuditAction.ORDER_APPROVED, entry.action());
        assertEquals(ADMIN, entry.actorUserId());
        assertTrue(entry.details().startsWith("Continuar con el borrador"));
    }

    @Test
    void reachingTheMinimumByEditingTheLinesClosesTheAlert() {
        // Café pide 600.000 y va en 450.000: con 40 unidades de 15.000 llega justo.
        PurchaseOrder order = draft();
        Alert alert = moqAlertFor(order);

        service.updateOrderLines(order.getId(), List.of(new OrderLineEdit(60L, 40, false)));

        assertTrue(alerts.findById(alert.getId()).orElseThrow().isResolved());
        assertFalse(service.isBelowMinimum(order.getId()));
    }

    @Test
    void aDraftBelowTheSupplierMinimumCannotContinueEither() {
        PurchaseOrder order = draft();

        assertThrows(IllegalStateException.class, () -> service.continueDespiteBudget(order.getId(), ADMIN));
        assertEquals(OrderStatus.DRAFT, service.getOrder(order.getId()).getStatus());
    }

    @Test
    void aDraftWithoutSupplierCannotContinue() {
        PurchaseOrder noSupplier = PurchaseOrder.draft(null, NOW);
        noSupplier.addLine(new PurchaseOrderLine(null, null, 60L, 30, 0, new BigDecimal("15000"), false));
        Long id = orders.save(noSupplier).getId();

        assertThrows(IllegalArgumentException.class, () -> service.continueDespiteBudget(id, ADMIN));
        assertEquals(OrderStatus.DRAFT, service.getOrder(id).getStatus());
    }

    // ---------- Aplazar al siguiente periodo ----------

    @Test
    void deferringKeepsTheDraftMarkedAuditsItAndClosesItsAlert() {
        PurchaseOrder order = draft();
        Alert alert = moqAlertFor(order);

        PurchaseOrder deferred = service.deferToNextPeriod(order.getId(), ADMIN);

        assertEquals(OrderStatus.DRAFT, deferred.getStatus());
        assertTrue(deferred.isDeferredByBudget());
        assertTrue(alert.isResolved());
        AuditLog entry = onlyAuditEntry();
        assertEquals(AuditAction.ORDER_DEFERRED_BY_BUDGET, entry.action());
        assertEquals(ADMIN, entry.actorUserId());
    }

    @Test
    void anApprovedOrderCannotBeDeferred() {
        PurchaseOrder order = draft();
        order.approve(NOW);
        orders.save(order);

        assertThrows(IllegalStateException.class, () -> service.deferToNextPeriod(order.getId(), ADMIN));
        assertTrue(auditLogs.all().isEmpty());
    }

    private AuditLog onlyAuditEntry() {
        List<AuditLog> entries = auditLogs.all();
        assertEquals(1, entries.size());
        return entries.get(0);
    }
}