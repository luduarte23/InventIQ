package com.inventiq.application.admin;

import java.math.BigDecimal;
import java.time.Clock;
import java.time.DayOfWeek;
import java.time.Instant;
import java.time.LocalDate;
import java.time.temporal.TemporalAdjusters;
import java.util.EnumSet;
import java.util.Set;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import com.inventiq.domain.model.OrderStatus;
import com.inventiq.domain.model.PurchaseOrder;
import com.inventiq.domain.port.AlertRepository;
import com.inventiq.domain.port.PurchaseOrderRepository;
import com.inventiq.domain.port.SaleRepository;
import com.inventiq.domain.port.SettingsRepository;

@Service
@Transactional(readOnly = true)
public class AdminDashboardServiceImpl implements AdminDashboardService {

    /** Estados de un pedido que ya se aprobó: su costo cuenta contra el presupuesto. */
    private static final Set<OrderStatus> APPROVED_OR_LATER = EnumSet.of(OrderStatus.APPROVED,
            OrderStatus.SENT, OrderStatus.PARTIALLY_RECEIVED, OrderStatus.RECEIVED, OrderStatus.CLOSED);

    private final SettingsRepository settings;
    private final PurchaseOrderRepository orders;
    private final AlertRepository alerts;
    private final SaleRepository sales;
    private final Clock clock;

    public AdminDashboardServiceImpl(SettingsRepository settings, PurchaseOrderRepository orders,
                                     AlertRepository alerts, SaleRepository sales, Clock clock) {
        this.settings = settings;
        this.orders = orders;
        this.alerts = alerts;
        this.sales = sales;
        this.clock = clock;
    }

    @Override
    public AdminDashboard dashboard() {
        LocalDate today = LocalDate.now(clock);
        Instant startOfDay = today.atStartOfDay(clock.getZone()).toInstant();
        Instant startOfWeek = today.with(TemporalAdjusters.previousOrSame(DayOfWeek.MONDAY))
                .atStartOfDay(clock.getZone()).toInstant();

        BigDecimal committed = BigDecimal.ZERO;
        for (OrderStatus status : APPROVED_OR_LATER) {
            for (PurchaseOrder order : orders.findByStatus(status)) {
                if (order.getApprovedAt() != null && !order.getApprovedAt().isBefore(startOfWeek)) {
                    committed = committed.add(order.getTotalCost());
                }
            }
        }
        int drafts = (int) orders.findByStatus(OrderStatus.DRAFT).stream()
                .filter(o -> o.getSupplierId() != null).count();
        int units = sales.unitsSoldSinceByProduct(startOfDay).values().stream()
                .mapToInt(Integer::intValue).sum();

        return new AdminDashboard(settings.get().getWeeklyBudget(), committed, drafts,
                alerts.findUnresolved().size(), units);
    }
}
