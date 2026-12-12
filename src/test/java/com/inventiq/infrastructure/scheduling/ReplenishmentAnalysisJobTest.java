package com.inventiq.infrastructure.scheduling;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.inventiq.application.notification.AdminSummaryService;
import com.inventiq.application.replenishment.BudgetResult;
import com.inventiq.application.replenishment.ReplenishmentService;
import com.inventiq.application.replenishment.ReplenishmentSummary;
import java.math.BigDecimal;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.scheduling.support.CronExpression;

/** La tarea diaria de reabastecimiento (A14) y su resumen (A16), con reloj fijo y Mockito. */
class ReplenishmentAnalysisJobTest {

    private static final ZoneId BOGOTA = ZoneId.of("America/Bogota");

    private final ReplenishmentService replenishment = mock(ReplenishmentService.class);
    private final AdminSummaryService summary = mock(AdminSummaryService.class);

    @Test
    void itRunsTheAnalysisAndSendsTheSummaryWithTheDateOfBogota() {
        // 03:00 UTC del 12 de diciembre todavía es 11 de diciembre en Bogotá.
        Clock clock = Clock.fixed(Instant.parse("2026-12-12T03:00:00Z"), BOGOTA);
        ReplenishmentSummary result = new ReplenishmentSummary(3, List.of(),
                new BudgetResult(List.of(), List.of(), BigDecimal.ZERO));
        when(replenishment.runReplenishmentAnalysis()).thenReturn(result);

        new ReplenishmentAnalysisJob(replenishment, summary, clock).run();

        verify(summary).sendReplenishmentSummary(LocalDate.of(2026, 12, 11), result);
    }

    @Test
    void aFailureDoesNotStopTheApplicationAndSendsNoSummary() {
        when(replenishment.runReplenishmentAnalysis()).thenThrow(new IllegalStateException("base ocupada"));

        assertDoesNotThrow(() -> new ReplenishmentAnalysisJob(replenishment, summary, Clock.system(BOGOTA)).run());
        verify(summary, never()).sendReplenishmentSummary(any(), any());
    }

    @Test
    void byDefaultItRunsEveryDayAtTenPastSixAfterTheExpiryReview() throws Exception {
        Scheduled scheduled = ReplenishmentAnalysisJob.class.getMethod("run").getAnnotation(Scheduled.class);
        String cron = scheduled.cron().replaceAll("^\\$\\{[^:]+:(.*)}$", "$1");

        LocalDateTime next = CronExpression.parse(cron).next(LocalDateTime.of(2026, 12, 11, 7, 30));

        assertEquals(LocalDateTime.of(2026, 12, 12, 6, 10), next);
        assertEquals("America/Bogota", scheduled.zone());
    }
}
