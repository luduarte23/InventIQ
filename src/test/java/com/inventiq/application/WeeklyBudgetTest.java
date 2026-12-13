package com.inventiq.application;

import static org.junit.jupiter.api.Assertions.assertEquals;

import com.inventiq.domain.model.OrderStatus;
import com.inventiq.domain.model.PurchaseOrder;
import com.inventiq.domain.model.PurchaseOrderLine;
import com.inventiq.fakes.InMemoryPurchaseOrderRepository;
import java.math.BigDecimal;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneId;
import java.util.List;
import org.junit.jupiter.api.Test;

/** La semana empieza el lunes a las 00:00 (hora de Bogotá) y se cuenta desde la aprobación. */
class WeeklyBudgetTest {

    // Jueves 10 de diciembre de 2026, 10:00 en Bogotá. La semana empezó el lunes 7 a las 00:00.
    private static final Clock CLOCK = Clock.fixed(Instant.parse("2026-12-10T15:00:00Z"),
            ZoneId.of("America/Bogota"));
    private final InMemoryPurchaseOrderRepository orders = new InMemoryPurchaseOrderRepository();

    @Test
    void theWeekStartsOnMondayAtMidnightInTheClockZone() {
        assertEquals(Instant.parse("2026-12-07T05:00:00Z"), WeeklyBudget.startOfWeek(CLOCK));
    }

    @Test
    void onlyOrdersApprovedSinceMondayCount() {
        approved("100000", "2026-12-07T05:00:00Z");   // lunes 00:00: cuenta
        approved("50000", "2026-12-07T04:59:59Z");    // domingo 23:59: semana pasada
        orders.save(order("70000", OrderStatus.DRAFT)); // borrador: no ha gastado nada

        assertEquals(0, new BigDecimal("100000").compareTo(WeeklyBudget.committed(orders, CLOCK)));
        assertEquals(0, new BigDecimal("400000").compareTo(
                WeeklyBudget.remaining(new BigDecimal("500000"), orders, CLOCK)));
    }

    @Test
    void whatRemainsIsNeverNegative() {
        approved("600000", "2026-12-08T15:00:00Z");

        assertEquals(0, WeeklyBudget.remaining(new BigDecimal("500000"), orders, CLOCK).signum());
    }

    private void approved(String total, String approvedAt) {
        PurchaseOrder order = order(total, OrderStatus.DRAFT);
        order.approve(Instant.parse(approvedAt));
        orders.save(order);
    }

    private static PurchaseOrder order(String total, OrderStatus status) {
        return new PurchaseOrder(null, 1L, status, false, false, Instant.parse("2026-12-01T15:00:00Z"),
                null, null, null, List.of(new PurchaseOrderLine(null, null, 1L, 1, 0,
                        new BigDecimal(total), false)));
    }
}
