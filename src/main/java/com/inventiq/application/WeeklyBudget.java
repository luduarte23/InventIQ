package com.inventiq.application;

import java.math.BigDecimal;
import java.time.Clock;
import java.time.DayOfWeek;
import java.time.Instant;
import java.time.LocalDate;
import java.time.temporal.TemporalAdjusters;
import java.util.EnumSet;
import java.util.Set;

import com.inventiq.domain.model.OrderStatus;
import com.inventiq.domain.model.PurchaseOrder;
import com.inventiq.domain.port.PurchaseOrderRepository;

/**
 * El presupuesto de la semana en curso. La semana va de lunes a domingo, hora del Clock (Bogotá):
 * no se guarda en ningún lado, se calcula con la fecha de aprobación de cada pedido. Así el lunes
 * a las 00:00 lo comprometido vuelve a cero solo.
 * <p>
 * Lo usan el inicio (indicador "Comprometido esta semana"), el análisis de reabastecimiento
 * (reparte solo lo que queda) y la aprobación de pedidos (no deja aprobar lo que no cabe).
 */
public final class WeeklyBudget {

    /** Estados de un pedido que ya se aprobó: su costo cuenta contra el presupuesto. */
    private static final Set<OrderStatus> APPROVED_OR_LATER = EnumSet.of(OrderStatus.APPROVED,
            OrderStatus.SENT, OrderStatus.PARTIALLY_RECEIVED, OrderStatus.RECEIVED, OrderStatus.CLOSED);

    private WeeklyBudget() {
    }

    /** El lunes de esta semana a las 00:00. */
    public static Instant startOfWeek(Clock clock) {
        return LocalDate.now(clock).with(TemporalAdjusters.previousOrSame(DayOfWeek.MONDAY))
                .atStartOfDay(clock.getZone()).toInstant();
    }

    /** Suma de los pedidos aprobados desde el lunes (aunque ya se hayan enviado o recibido). */
    public static BigDecimal committed(PurchaseOrderRepository orders, Clock clock) {
        Instant start = startOfWeek(clock);
        BigDecimal committed = BigDecimal.ZERO;
        for (OrderStatus status : APPROVED_OR_LATER) {
            for (PurchaseOrder order : orders.findByStatus(status)) {
                if (order.getApprovedAt() != null && !order.getApprovedAt().isBefore(start)) {
                    committed = committed.add(order.getTotalCost());
                }
            }
        }
        return committed;
    }

    /** Lo que queda del presupuesto semanal; nunca negativo. */
    public static BigDecimal remaining(BigDecimal weeklyBudget, PurchaseOrderRepository orders, Clock clock) {
        return weeklyBudget.subtract(committed(orders, clock)).max(BigDecimal.ZERO);
    }
}
