package com.inventiq.infrastructure.scheduling;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.inventiq.application.notification.AdminSummaryService;
import com.inventiq.application.pricing.DiscountApplied;
import com.inventiq.application.pricing.DiscountService;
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

/** La tarea diaria de vencimientos (A14) y su resumen (A16), con reloj fijo y servicios de Mockito. */
class ExpiryReviewJobTest {

    private static final ZoneId BOGOTA = ZoneId.of("America/Bogota");

    private final DiscountService discounts = mock(DiscountService.class);
    private final AdminSummaryService summary = mock(AdminSummaryService.class);

    @Test
    void itReviewsTheDateOfBogotaAndNotTheOneOfTheServer() {
        // 03:00 UTC del 5 de diciembre todavía es 4 de diciembre en Bogotá.
        Clock clock = Clock.fixed(Instant.parse("2026-12-05T03:00:00Z"), BOGOTA);

        new ExpiryReviewJob(discounts, summary, clock).run();

        verify(discounts).runDailyExpiryReview(LocalDate.of(2026, 12, 4));
    }

    @Test
    void afterTheReviewItSendsTheSummaryWithItsChanges() {
        Clock clock = Clock.fixed(Instant.parse("2026-12-05T11:00:00Z"), BOGOTA);
        List<DiscountApplied> changes = List.of(new DiscountApplied(1L, BigDecimal.ZERO, new BigDecimal("20")));
        when(discounts.runDailyExpiryReview(any())).thenReturn(changes);

        new ExpiryReviewJob(discounts, summary, clock).run();

        verify(summary).sendExpiryReviewSummary(LocalDate.of(2026, 12, 5), changes);
    }

    @Test
    void aFailureDoesNotStopTheApplicationAndSendsNoSummary() {
        when(discounts.runDailyExpiryReview(any())).thenThrow(new IllegalStateException("base ocupada"));

        assertDoesNotThrow(() -> new ExpiryReviewJob(discounts, summary, Clock.system(BOGOTA)).run());
        verify(summary, never()).sendExpiryReviewSummary(any(), any());
    }

    @Test
    void byDefaultItRunsEveryDayAtSixInTheMorningOfBogota() throws Exception {
        Scheduled scheduled = ExpiryReviewJob.class.getMethod("run").getAnnotation(Scheduled.class);
        String cron = scheduled.cron().replaceAll("^\\$\\{[^:]+:(.*)}$", "$1");

        LocalDateTime next = CronExpression.parse(cron).next(LocalDateTime.of(2026, 12, 4, 7, 30));

        assertEquals(LocalDateTime.of(2026, 12, 5, 6, 0), next);
        assertEquals("America/Bogota", scheduled.zone());
    }
}