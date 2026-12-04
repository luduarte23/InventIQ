package com.inventiq.infrastructure.scheduling;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.inventiq.application.pricing.DiscountService;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.ZoneId;
import org.junit.jupiter.api.Test;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.scheduling.support.CronExpression;

/** La tarea diaria de vencimientos (A14) con reloj fijo y un DiscountService de Mockito. */
class ExpiryReviewJobTest {

    private static final ZoneId BOGOTA = ZoneId.of("America/Bogota");

    private final DiscountService discounts = mock(DiscountService.class);

    @Test
    void itReviewsTheDateOfBogotaAndNotTheOneOfTheServer() {
        // 03:00 UTC del 5 de diciembre todavía es 4 de diciembre en Bogotá.
        Clock clock = Clock.fixed(Instant.parse("2026-12-05T03:00:00Z"), BOGOTA);

        new ExpiryReviewJob(discounts, clock).run();

        verify(discounts).runDailyExpiryReview(LocalDate.of(2026, 12, 4));
    }

    @Test
    void aFailureDoesNotStopTheApplication() {
        when(discounts.runDailyExpiryReview(any())).thenThrow(new IllegalStateException("base ocupada"));

        assertDoesNotThrow(() -> new ExpiryReviewJob(discounts, Clock.system(BOGOTA)).run());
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
