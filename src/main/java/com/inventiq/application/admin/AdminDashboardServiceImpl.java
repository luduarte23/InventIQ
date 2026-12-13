package com.inventiq.application.admin;

import java.math.BigDecimal;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import com.inventiq.application.WeeklyBudget;
import com.inventiq.domain.model.OrderStatus;
import com.inventiq.domain.port.AlertRepository;
import com.inventiq.domain.port.PurchaseOrderRepository;
import com.inventiq.domain.port.SaleRepository;
import com.inventiq.domain.port.SettingsRepository;

@Service
@Transactional(readOnly = true)
public class AdminDashboardServiceImpl implements AdminDashboardService {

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

        BigDecimal committed = WeeklyBudget.committed(orders, clock);
        int drafts = (int) orders.findByStatus(OrderStatus.DRAFT).stream()
                .filter(o -> o.getSupplierId() != null).count();
        int units = sales.unitsSoldSinceByProduct(startOfDay).values().stream()
                .mapToInt(Integer::intValue).sum();

        return new AdminDashboard(settings.get().getWeeklyBudget(), committed, drafts,
                alerts.findUnresolved().size(), units);
    }
}
