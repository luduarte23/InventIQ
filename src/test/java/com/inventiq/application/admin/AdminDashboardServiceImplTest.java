package com.inventiq.application.admin;

import java.math.BigDecimal;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneId;

import static org.junit.jupiter.api.Assertions.assertEquals;
import org.junit.jupiter.api.Test;

import com.inventiq.domain.model.Alert;
import com.inventiq.domain.model.AlertType;
import com.inventiq.domain.model.PurchaseOrder;
import com.inventiq.domain.model.PurchaseOrderLine;
import com.inventiq.domain.model.Sale;
import com.inventiq.domain.model.SaleItem;
import com.inventiq.domain.model.Settings;
import com.inventiq.fakes.InMemoryAlertRepository;
import com.inventiq.fakes.InMemoryPurchaseOrderRepository;
import com.inventiq.fakes.InMemorySaleRepository;
import com.inventiq.fakes.InMemorySettingsRepository;

/** Indicadores del inicio del administrador. Prueba simple con fakes, sin Spring. */
class AdminDashboardServiceImplTest {

    /** Jueves 10 de diciembre, 10:00 en Bogotá. La semana empezó el lunes 7 a las 00:00. */
    private static final Instant NOW = Instant.parse("2026-12-10T15:00:00Z");
    private static final Instant MONDAY = Instant.parse("2026-12-07T05:00:00Z");
    private static final Clock CLOCK = Clock.fixed(NOW, ZoneId.of("America/Bogota"));

    private final InMemoryPurchaseOrderRepository orders = new InMemoryPurchaseOrderRepository();
    private final InMemoryAlertRepository alerts = new InMemoryAlertRepository();
    private final InMemorySaleRepository sales = new InMemorySaleRepository();
    private final AdminDashboardServiceImpl service = new AdminDashboardServiceImpl(
            new InMemorySettingsRepository(Settings.withDefaults(new BigDecimal("500000"), "+573001234567")),
            orders, alerts, sales, CLOCK);

    /** Pedido de 10 unidades a $ 10.000 = $ 100.000. */
    private PurchaseOrder order(Long supplierId) {
        PurchaseOrder order = PurchaseOrder.draft(supplierId, MONDAY.minusSeconds(86_400 * 7));
        order.addLine(new PurchaseOrderLine(null, null, 7L, 10, 0, new BigDecimal("10000"), false));
        return order;
    }

    private void approved(Instant when) {
        PurchaseOrder order = order(1L);
        order.approve(when);
        orders.save(order);
    }

    private void sale(Instant when, int units) {
        Sale sale = Sale.open(2L, when);
        sale.addItem(new SaleItem(null, null, 7L, 3L, units, new BigDecimal("3000"), null));
        sale.close(when);
        sales.save(sale);
    }

    @Test
    void onlyOrdersApprovedThisWeekCountAgainstTheBudget() {
        approved(MONDAY);                       // entra: justo al empezar la semana
        PurchaseOrder sent = order(1L);
        sent.approve(NOW.minusSeconds(3600));
        sent.markSent(NOW);
        orders.save(sent);                      // entra: aprobado esta semana, ya enviado
        approved(MONDAY.minusSeconds(1));       // no entra: domingo de la semana pasada
        orders.save(order(1L));                 // no entra: sigue en borrador

        AdminDashboard dashboard = service.dashboard();

        assertEquals(0, new BigDecimal("200000").compareTo(dashboard.committedThisWeek()));
        assertEquals(40, dashboard.budgetUsedPercent());
    }

    @Test
    void countsDraftsWithSupplierAndUnresolvedAlerts() {
        orders.save(order(1L));
        orders.save(order(2L));
        orders.save(order(null));               // sin proveedor: no se puede aprobar
        alerts.save(Alert.raise(AlertType.LOW_STOCK, "Quedan 2", "Product", 7L, NOW));
        Alert resolved = Alert.raise(AlertType.LOW_STOCK, "Quedan 1", "Product", 8L, NOW);
        resolved.resolve();
        alerts.save(resolved);

        AdminDashboard dashboard = service.dashboard();

        assertEquals(2, dashboard.pendingDrafts());
        assertEquals(1, dashboard.openAlerts());
    }

    @Test
    void unitsSoldTodayStartAtMidnightInBogota() {
        sale(NOW.minusSeconds(3600), 3);                     // hoy a las 9:00
        sale(Instant.parse("2026-12-10T05:00:00Z"), 2);      // hoy a las 00:00
        sale(Instant.parse("2026-12-10T04:59:00Z"), 5);      // ayer a las 23:59

        assertEquals(5, service.dashboard().unitsSoldToday());
    }

    @Test
    void budgetBarIsCappedAtOneHundredAndHandlesAZeroBudget() {
        assertEquals(100, new AdminDashboard(new BigDecimal("100"), new BigDecimal("150"), 0, 0, 0).budgetUsedPercent());
        assertEquals(0, new AdminDashboard(BigDecimal.ZERO, BigDecimal.ZERO, 0, 0, 0).budgetUsedPercent());
        assertEquals(100, new AdminDashboard(BigDecimal.ZERO, BigDecimal.ONE, 0, 0, 0).budgetUsedPercent());
    }
}
