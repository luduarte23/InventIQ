package com.inventiq.domain.rules;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

import java.math.BigDecimal;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

/** La escala definida en B11, celda por celda y en sus bordes. */
class ExpiryDiscountScaleTest {

    @ParameterizedTest(name = "{0} días y {1} de {2} en riesgo: {3} %")
    @CsvSource({
        // días, en riesgo, restantes, porcentaje
        " 0, 1, 9, 15", " 0, 5, 9, 20", " 0, 9, 9, 22",
        " 3, 3, 9, 15", " 3, 6, 9, 20", " 3, 7, 9, 22",
        " 4, 3, 9, 10", " 4, 6, 9, 15", " 4, 7, 9, 20",
        " 7, 3, 9, 10", " 7, 6, 9, 15", " 7, 7, 9, 20",
        " 8, 3, 9,  5", " 8, 6, 9, 10", " 8, 7, 9, 15",
        "15, 3, 9,  5", "15, 6, 9, 10", "15, 7, 9, 15",
        "16, 3, 9,  5", "16, 6, 9,  5", "16, 7, 9, 10",
        "90, 3, 9,  5", "90, 6, 9,  5", "90, 9, 9, 10"})
    void everyCellOfTheScale(int days, int atRisk, int remaining, int percent) {
        assertEquals(BigDecimal.valueOf(percent), ExpiryDiscountScale.percentFor(days, atRisk, remaining));
    }

    @Test
    void us04Scenario1_fiveOfFifteenIsExactlyOneThirdAndGetsFivePercent() {
        assertEquals(BigDecimal.valueOf(5), ExpiryDiscountScale.percentFor(10, 5, 15));
        assertEquals(BigDecimal.valueOf(10), ExpiryDiscountScale.percentFor(10, 6, 15));
    }

    @Test
    void withoutUnitsAtRiskThereIsNoDiscount() {
        assertEquals(BigDecimal.ZERO, ExpiryDiscountScale.percentFor(0, 0, 9));
        assertEquals(BigDecimal.ZERO, ExpiryDiscountScale.percentFor(20, 0, 9));
    }

    @Test
    void impossibleValuesAreRejected() {
        assertThrows(IllegalArgumentException.class, () -> ExpiryDiscountScale.percentFor(-1, 1, 9));
        assertThrows(IllegalArgumentException.class, () -> ExpiryDiscountScale.percentFor(5, -1, 9));
        assertThrows(IllegalArgumentException.class, () -> ExpiryDiscountScale.percentFor(5, 10, 9));
    }
}
