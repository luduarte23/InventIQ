package com.inventiq.application.pricing;

import com.inventiq.domain.port.SaleRepository;
import com.inventiq.domain.port.SettingsRepository;
import com.inventiq.domain.rules.SalesVelocityCalculator;
import java.math.BigDecimal;
import java.time.Clock;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.Optional;

/**
 * Velocidad de ventas de un producto en la ventana configurada, igual que la calcula el motor de
 * reabastecimiento. La comparten la revisión diaria y la pantalla de vencimientos.
 */
class ProductVelocity {

    private final SaleRepository sales;
    private final SettingsRepository settings;
    private final Clock clock;

    ProductVelocity(SaleRepository sales, SettingsRepository settings, Clock clock) {
        this.sales = sales;
        this.settings = settings;
        this.clock = clock;
    }

    /** Unidades por día; vacío si el producto no tuvo ventas en la ventana. */
    Optional<BigDecimal> of(Long productId) {
        int days = settings.get().getSalesWindowDays();
        Instant since = Instant.now(clock).minus(days, ChronoUnit.DAYS);
        return SalesVelocityCalculator.unitsPerDay(sales.unitsSoldSince(productId, since), days);
    }
}
