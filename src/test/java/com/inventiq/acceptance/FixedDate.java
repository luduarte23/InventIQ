package com.inventiq.acceptance;

import java.time.Clock;
import java.time.LocalDate;
import java.time.ZoneId;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Primary;

/**
 * Para toda la aplicación, hoy es 5 de octubre de 2026: así las pruebas usan las mismas fechas que
 * los escenarios Gherkin del Entregable 1 y dan igual cualquier día que se ejecuten.
 */
@TestConfiguration
class FixedDate {

    private static final ZoneId BOGOTA = ZoneId.of("America/Bogota");

    @Bean
    @Primary
    Clock fixedClock() {
        return Clock.fixed(LocalDate.of(2026, 10, 5).atTime(10, 0).atZone(BOGOTA).toInstant(), BOGOTA);
    }
}
