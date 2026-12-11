package com.inventiq.application.purchasing;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.math.BigDecimal;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneId;
import java.util.List;

import org.junit.jupiter.api.Test;

import com.inventiq.domain.model.Alert;
import com.inventiq.domain.model.AlertType;
import com.inventiq.domain.model.AuditAction;
import com.inventiq.domain.model.AuditLog;
import com.inventiq.domain.model.OrderStatus;
import com.inventiq.domain.model.PurchaseOrder;
import com.inventiq.domain.model.PurchaseOrderLine;
import com.inventiq.domain.model.Settings;
import com.inventiq.domain.port.NotificationResult;
import com.inventiq.fakes.InMemoryAlertRepository;
import com.inventiq.fakes.InMemoryAuditLogRepository;
import com.inventiq.fakes.InMemoryBatchRepository;
import com.inventiq.fakes.InMemoryProductRepository;
import com.inventiq.fakes.InMemoryPurchaseOrderRepository;
import com.inventiq.fakes.InMemorySettingsRepository;
import com.inventiq.fakes.InMemorySupplierRepository;

/** D11: cancelar pedidos. Repositorios falsos y reloj fijo: sin Spring ni base de datos. */
class OrderCancellationTest {

    private static final Instant NOW = Instant.parse("2026-12-10T15:00:00Z");
    private static final Clock CLOCK = Clock.fixed(NOW, ZoneId.of("America/Bogota"));
    private static final Long ADMIN = 1L;

    private final InMemoryPurchaseOrderRepository orders = new InMemoryPurchaseOrderRepository();
    private final InMemoryAlertRepository alerts = new InMemoryAlertRepository();
    private final InMemoryAuditLogRepository auditLogs = new InMemoryAuditLogRepository();
    private final PurchasingServiceImpl service = new PurchasingServiceImpl(
            new InMemorySettingsRepository(Settings.withDefaults(new BigDecimal("500000"), "+573001234567")),
            new InMemoryBatchRepository(), orders, new InMemoryProductRepository(),
            new InMemorySupplierRepository(), (number, body) -> NotificationResult.ok("SM1"),
            new DatabaseAlertService(alerts, CLOCK), alerts, new DatabaseAuditRecorder(auditLogs, CLOCK), CLOCK);

    /** Pedido del proveedor 1 con 10 unidades del producto 7 a $ 2.100, en el estado pedido. */
    private PurchaseOrder order(OrderStatus status) {
        PurchaseOrder order = PurchaseOrder.draft(1L, NOW);
        order.addLine(new PurchaseOrderLine(null, null, 7L, 10, 0, new BigDecimal("2100"), false));
        if (status != OrderStatus.DRAFT) {
            order.approve(NOW);
        }
        if (status == OrderStatus.SENT || status == OrderStatus.PARTIALLY_RECEIVED) {
            order.markSent(NOW);
        }
        if (status == OrderStatus.PARTIALLY_RECEIVED) {
            order.registerReception(7L, 4, NOW);
        }
        return orders.save(order);
    }

    @Test
    void draftApprovedAndSentOrdersAreCancelled() {
        for (OrderStatus status : List.of(OrderStatus.DRAFT, OrderStatus.APPROVED, OrderStatus.SENT)) {
            PurchaseOrder order = order(status);

            assertEquals(OrderStatus.CANCELLED, service.cancelOrder(order.getId(), ADMIN).getStatus());
        }
    }

    @Test
    void theCancellationIsAuditedWithTheStatusItHad() {
        PurchaseOrder order = order(OrderStatus.SENT);

        service.cancelOrder(order.getId(), ADMIN);

        List<AuditLog> entries = auditLogs.all();
        assertEquals(1, entries.size());
        assertEquals(AuditAction.ORDER_CANCELLED, entries.get(0).action());
        assertEquals(ADMIN, entries.get(0).actorUserId());
        assertEquals("Cancelado en estado SENT: 1 productos por $ 21000.00", entries.get(0).details());
    }

    @Test
    void aCancelledOrderNoLongerAwaitsReception() {
        PurchaseOrder order = order(OrderStatus.SENT);
        assertEquals(1, service.ordersAwaitingReception().size());

        service.cancelOrder(order.getId(), ADMIN);

        assertTrue(service.ordersAwaitingReception().isEmpty());
    }

    @Test
    void theAlertsOfTheCancelledOrderAreClosedButNotThoseOfOthers() {
        PurchaseOrder order = order(OrderStatus.DRAFT);
        PurchaseOrder other = order(OrderStatus.DRAFT);
        Alert mine = alerts.save(Alert.raise(AlertType.ORDER_BELOW_MOQ_NO_BUDGET, "No llega al mínimo",
                "PurchaseOrder", order.getId(), NOW));
        Alert theirs = alerts.save(Alert.raise(AlertType.ORDER_BELOW_MOQ_NO_BUDGET, "No llega al mínimo",
                "PurchaseOrder", other.getId(), NOW));

        service.cancelOrder(order.getId(), ADMIN);

        assertTrue(mine.isResolved());
        assertFalse(theirs.isResolved());
    }

    @Test
    void aPartiallyReceivedOrderCannotBeCancelledAndNothingIsAudited() {
        PurchaseOrder order = order(OrderStatus.PARTIALLY_RECEIVED);

        assertThrows(IllegalStateException.class, () -> service.cancelOrder(order.getId(), ADMIN));
        assertEquals(OrderStatus.PARTIALLY_RECEIVED, service.getOrder(order.getId()).getStatus());
        assertTrue(auditLogs.all().isEmpty());
    }

    @Test
    void aCancelledOrderCannotBeCancelledAgain() {
        PurchaseOrder order = order(OrderStatus.DRAFT);
        service.cancelOrder(order.getId(), ADMIN);

        assertThrows(IllegalStateException.class, () -> service.cancelOrder(order.getId(), ADMIN));
    }

    @Test
    void anUnknownOrderIsRejected() {
        assertThrows(IllegalArgumentException.class, () -> service.cancelOrder(999L, ADMIN));
    }
}