package com.inventiq.application.pricing;

import com.inventiq.application.purchasing.DatabaseAlertService;
import com.inventiq.application.purchasing.DatabaseAuditRecorder;
import com.inventiq.domain.model.Alert;
import com.inventiq.domain.model.AuditLog;
import com.inventiq.domain.model.Batch;
import com.inventiq.domain.model.Product;
import com.inventiq.domain.model.Sale;
import com.inventiq.domain.model.SaleItem;
import com.inventiq.domain.model.Settings;
import com.inventiq.fakes.InMemoryAlertRepository;
import com.inventiq.fakes.InMemoryAuditLogRepository;
import com.inventiq.fakes.InMemoryBatchRepository;
import com.inventiq.fakes.InMemoryProductRepository;
import com.inventiq.fakes.InMemorySaleRepository;
import com.inventiq.fakes.InMemorySettingsRepository;
import java.math.BigDecimal;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.time.temporal.ChronoUnit;
import java.util.List;

/**
 * Tienda en memoria para probar los descuentos: repositorios falsos, reloj fijo y los servicios
 * armados a mano. Sin Spring ni base de datos.
 */
class PricingScenario {

    static final LocalDate TODAY = LocalDate.of(2026, 12, 4);
    static final Long ADMIN = 1L;
    private static final ZoneId BOGOTA = ZoneId.of("America/Bogota");
    private static final Clock CLOCK = Clock.fixed(TODAY.atTime(6, 0).atZone(BOGOTA).toInstant(), BOGOTA);

    final InMemoryProductRepository products = new InMemoryProductRepository();
    final InMemoryBatchRepository batches = new InMemoryBatchRepository();
    final InMemorySaleRepository sales = new InMemorySaleRepository();
    final InMemoryAlertRepository alerts = new InMemoryAlertRepository();
    final InMemoryAuditLogRepository auditLogs = new InMemoryAuditLogRepository();
    // Ventana de ventas de 30 días y horizonte de vencimientos de 30 días (valores por defecto).
    final InMemorySettingsRepository settings = new InMemorySettingsRepository(
            Settings.withDefaults(new BigDecimal("500000"), "+573001234567"));

    final DiscountServiceImpl discounts = new DiscountServiceImpl(products, batches, sales, settings,
            alerts, new DatabaseAlertService(alerts, CLOCK), new DatabaseAuditRecorder(auditLogs, CLOCK),
            CLOCK);

    /** Perecedero activo de 4.000 con costo 3.000: el margen (25 %) no limita la escala. */
    Product perishable(Long id, String name) {
        return product(id, name, true, true);
    }

    Product product(Long id, String name, boolean perishable, boolean active) {
        return products.save(new Product(id, "770000000000" + id, name, new BigDecimal("4000.00"),
                new BigDecimal("3000.00"), perishable, null, 0, 0, active, 0L));
    }

    Batch batch(Long productId, int remaining, int expiresInDays) {
        return batch(productId, remaining, TODAY.plusDays(expiresInDays), "3000.00");
    }

    Batch batch(Long productId, int remaining, LocalDate expiration, String unitCost) {
        return batches.save(new Batch(null, productId, 50, remaining, expiration,
                Instant.parse("2026-11-20T15:00:00Z"), new BigDecimal(unitCost), null, null, 0L));
    }

    /** Ventas cerradas en los últimos 30 días: 30 unidades son 1 por día. */
    void sold(Long productId, int units) {
        Instant yesterday = Instant.now(CLOCK).minus(1, ChronoUnit.DAYS);
        Sale sale = Sale.open(9L, yesterday);
        sale.addItem(new SaleItem(null, null, productId, 999L, units, BigDecimal.TEN, BigDecimal.ZERO));
        sale.close(yesterday.plusSeconds(60));
        sales.save(sale);
    }

    List<DiscountApplied> review() {
        return discounts.runDailyExpiryReview(TODAY);
    }

    BigDecimal percentOf(Batch batch) {
        return batches.findById(batch.getId()).orElseThrow().getDiscountPercent();
    }

    List<Alert> openAlerts() {
        return alerts.findUnresolved();
    }

    List<AuditLog> audit() {
        return auditLogs.findRecent(50);
    }

    Clock clock() {
        return CLOCK;
    }
}
