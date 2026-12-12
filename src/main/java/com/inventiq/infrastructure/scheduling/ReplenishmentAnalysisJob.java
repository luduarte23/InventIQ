package com.inventiq.infrastructure.scheduling;

import com.inventiq.application.notification.AdminSummaryService;
import com.inventiq.application.replenishment.ReplenishmentService;
import com.inventiq.application.replenishment.ReplenishmentSummary;
import java.time.Clock;
import java.time.LocalDate;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

/**
 * Análisis diario de reabastecimiento (A14, segunda mitad; FR-03 a FR-06): a las 06:10 de Bogotá,
 * después de la revisión de vencimientos, llama a runReplenishmentAnalysis() (C13) y envía el
 * resumen al administrador (A16).
 *
 * No tiene lógica propia (acuerdos §7): es el mismo método que usa el botón de la pantalla de
 * reabastecimiento. Corre aparte de ExpiryReviewJob para que un fallo en una no impida la otra.
 */
@Component
public class ReplenishmentAnalysisJob {

    private static final Logger LOG = LoggerFactory.getLogger(ReplenishmentAnalysisJob.class);

    private final ReplenishmentService replenishment;
    private final AdminSummaryService summary;
    private final Clock clock;

    public ReplenishmentAnalysisJob(ReplenishmentService replenishment, AdminSummaryService summary,
                                    Clock clock) {
        this.replenishment = replenishment;
        this.summary = summary;
        this.clock = clock;
    }

    @Scheduled(cron = "${inventiq.scheduling.replenishment-analysis-cron:0 10 6 * * *}", zone = "America/Bogota")
    public void run() {
        LocalDate today = LocalDate.now(clock);
        try {
            ReplenishmentSummary result = replenishment.runReplenishmentAnalysis();
            LOG.info("Análisis de reabastecimiento del {}: {}", today, result.describe());
            summary.sendReplenishmentSummary(today, result);
        } catch (RuntimeException e) {
            // Un fallo se registra y no tumba la aplicación: mañana se vuelve a intentar, y el
            // administrador puede lanzarlo desde la pantalla de reabastecimiento.
            LOG.error("El análisis de reabastecimiento del {} falló", today, e);
        }
    }
}
