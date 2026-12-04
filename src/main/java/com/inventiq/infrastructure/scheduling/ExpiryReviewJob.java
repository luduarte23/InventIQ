package com.inventiq.infrastructure.scheduling;

import com.inventiq.application.pricing.DiscountService;
import java.time.Clock;
import java.time.LocalDate;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

/**
 * Revisión diaria de vencimientos (A14, FR-07): a las 06:00 de Bogotá llama a DiscountService.
 * No tiene lógica propia: es el mismo método que usa el botón "Revisar ahora" (acuerdos §7).
 *
 * La otra mitad de A14, el análisis de reabastecimiento, va en su propia tarea cuando exista
 * runReplenishmentAnalysis() (C13).
 */
@Component
public class ExpiryReviewJob {

    private static final Logger LOG = LoggerFactory.getLogger(ExpiryReviewJob.class);

    private final DiscountService discounts;
    private final Clock clock;

    public ExpiryReviewJob(DiscountService discounts, Clock clock) {
        this.discounts = discounts;
        this.clock = clock;
    }

    @Scheduled(cron = "${inventiq.scheduling.expiry-review-cron:0 0 6 * * *}", zone = "America/Bogota")
    public void run() {
        LocalDate today = LocalDate.now(clock);
        try {
            int changed = discounts.runDailyExpiryReview(today).size();
            LOG.info("Revisión de vencimientos del {}: {} lotes cambiaron de descuento", today, changed);
        } catch (RuntimeException e) {
            // Un fallo se registra y no tumba la aplicación: mañana se vuelve a intentar, y el
            // administrador puede lanzarla desde la pantalla de vencimientos.
            LOG.error("La revisión de vencimientos del {} falló", today, e);
        }
    }
}
