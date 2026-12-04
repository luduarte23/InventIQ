package com.inventiq.domain.rules;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.inventiq.domain.model.Batch;
import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import java.util.Optional;
import org.junit.jupiter.api.Test;

/** Regla de descuentos por vencimiento (B12), sin Spring ni base de datos. */
class ExpiryDiscountCalculatorTest {

    private static final LocalDate TODAY = LocalDate.of(2026, 12, 4);
    private static final BigDecimal PRICE = new BigDecimal("4000.00");
    private static final Optional<BigDecimal> ONE_PER_DAY = Optional.of(new BigDecimal("1.0000"));

    @Test
    void us04Scenario1_theDiscountDependsOnTheDaysLeftAndTheSalesRate() {
        ExpiryDiscount discount = discountOf(batch(15, 10, "3000"), ONE_PER_DAY);

        assertEquals(10, discount.daysToExpire());
        assertEquals(5, discount.unitsAtRisk());
        assertEquals(new BigDecimal("5"), discount.percent());
        assertFalse(discount.limitedByCost());
    }

    @Test
    void us04Scenario2_withoutSalesHistoryTheResultIsEmptyAndNotZero() {
        Batch batch = batch(15, 10, "3000");

        assertTrue(ExpiryDiscountCalculator.discountFor(batch, List.of(batch), Optional.empty(), PRICE, TODAY)
                .isEmpty());
    }

    @Test
    void aBatchThatWillSellInTimeGetsZeroPercent() {
        assertEquals(0, discountOf(batch(8, 10, "3000"), ONE_PER_DAY).percent().signum());
    }

    @Test
    void theAutomaticDiscountNeverSellsBelowTheCostOfTheBatch() {
        // Vence hoy con todo en riesgo: la escala pide 22 %. Con costo 3.600 sobre 4.000 el margen
        // es 10 %, así que el descuento se queda en 10 %.
        ExpiryDiscount discount = discountOf(batch(5, 0, "3600"), ONE_PER_DAY);

        assertEquals(new BigDecimal("22"), discount.scalePercent());
        assertEquals(new BigDecimal("10"), discount.percent());
        assertTrue(discount.limitedByCost());
    }

    @Test
    void theLimitByCostIsRoundedDownToAWholePercent() {
        assertEquals(new BigDecimal("22"), ExpiryDiscountCalculator.maxPercentAboveCost(
                new BigDecimal("1000"), new BigDecimal("780")));
        // 3.200 con costo 2.500 deja 21.875 %: se baja a 21 para no pasar el costo.
        assertEquals(new BigDecimal("21"), ExpiryDiscountCalculator.maxPercentAboveCost(
                new BigDecimal("3200"), new BigDecimal("2500")));
    }

    @Test
    void aProductSoldAtALossOrForFreeGetsNoAutomaticDiscount() {
        assertEquals(0, ExpiryDiscountCalculator.maxPercentAboveCost(
                new BigDecimal("2000"), new BigDecimal("2500")).signum());
        assertEquals(0, ExpiryDiscountCalculator.maxPercentAboveCost(
                BigDecimal.ZERO, new BigDecimal("2500")).signum());
        assertEquals(0, discountOf(batch(5, 0, "4500"), ONE_PER_DAY).percent().signum());
    }

    @Test
    void anExpiredBatchCannotBeEvaluated() {
        Batch expired = batch(5, -1, "3000");

        assertThrows(IllegalArgumentException.class, () -> discountOf(expired, ONE_PER_DAY));
    }

    private static ExpiryDiscount discountOf(Batch batch, Optional<BigDecimal> unitsPerDay) {
        return ExpiryDiscountCalculator.discountFor(batch, List.of(batch), unitsPerDay, PRICE, TODAY)
                .orElseThrow();
    }

    private static Batch batch(int remaining, int expiresInDays, String unitCost) {
        return new Batch(1L, 1L, 20, remaining, TODAY.plusDays(expiresInDays),
                Instant.parse("2026-11-20T15:00:00Z"), new BigDecimal(unitCost), null, null, 0L);
    }
}
