package com.inventiq.domain.rules;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.inventiq.domain.model.Batch;
import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import org.junit.jupiter.api.Test;

/** Unidades en riesgo de vencerse (B12), sin Spring ni base de datos. */
class ExpiryRiskCalculatorTest {

    private static final LocalDate TODAY = LocalDate.of(2026, 12, 4);
    private static final BigDecimal ONE_PER_DAY = new BigDecimal("1.0000");

    @Test
    void us04Scenario1_fifteenUnitsTenDaysAndOneSalePerDayLeaveFiveAtRisk() {
        ExpiryRisk risk = riskOfOnly(batch(1L, 15, 10), ONE_PER_DAY);

        assertEquals(10, risk.daysToExpire());
        assertEquals(5, risk.unitsAtRisk());
    }

    @Test
    void ifEverythingSellsInTimeNothingIsAtRisk() {
        assertEquals(0, riskOfOnly(batch(1L, 10, 10), ONE_PER_DAY).unitsAtRisk());
        assertEquals(0, riskOfOnly(batch(1L, 3, 10), ONE_PER_DAY).unitsAtRisk());
    }

    @Test
    void expectedSalesAreRoundedUp() {
        // 0.35 por día en 10 días son 3.5 unidades: se esperan 4, así que 6 quedan en riesgo.
        assertEquals(6, riskOfOnly(batch(1L, 10, 10), new BigDecimal("0.3500")).unitsAtRisk());
    }

    @Test
    void aBatchThatExpiresTodayHasAllItsUnitsAtRisk() {
        ExpiryRisk risk = riskOfOnly(batch(1L, 4, 0), ONE_PER_DAY);

        assertEquals(0, risk.daysToExpire());
        assertEquals(4, risk.unitsAtRisk());
    }

    @Test
    void theSecondBatchOnlyGetsTheSalesTheFirstOneLeaves() {
        // Se esperan 10 ventas en 10 días; 6 se las lleva el lote que vence antes. Al segundo le
        // quedan 4 y tiene 10 unidades: 6 en riesgo. Por separado habría dado 0.
        Batch first = batch(1L, 6, 8);
        Batch second = batch(2L, 10, 10);

        List<ExpiryRisk> risks = ExpiryRiskCalculator.risksOf(List.of(second, first), ONE_PER_DAY, TODAY);

        assertEquals(List.of(first, second), risks.stream().map(ExpiryRisk::batch).toList());
        assertEquals(0, risks.get(0).unitsAtRisk());
        assertEquals(6, risks.get(1).unitsAtRisk());
    }

    @Test
    void unitsTheFirstBatchCannotSellDoNotConsumeSalesOfTheSecondOne() {
        // El primero vence en 2 días: solo alcanza a vender 2 de sus 10. Los 8 días siguientes
        // se venden del segundo.
        List<ExpiryRisk> risks = ExpiryRiskCalculator.risksOf(
                List.of(batch(1L, 10, 2), batch(2L, 8, 10)), ONE_PER_DAY, TODAY);

        assertEquals(8, risks.get(0).unitsAtRisk());
        assertEquals(0, risks.get(1).unitsAtRisk());
    }

    @Test
    void expiredDepletedAndNonPerishableBatchesAreIgnored() {
        List<Batch> batches = List.of(batch(1L, 5, -1), batch(2L, 0, 5),
                new Batch(3L, 1L, 5, 5, null, Instant.EPOCH, BigDecimal.ONE, null, null, 0L));

        assertTrue(ExpiryRiskCalculator.risksOf(batches, ONE_PER_DAY, TODAY).isEmpty());
    }

    @Test
    void aNegativeVelocityIsRejected() {
        assertThrows(IllegalArgumentException.class,
                () -> ExpiryRiskCalculator.risksOf(List.of(), new BigDecimal("-1"), TODAY));
    }

    private static ExpiryRisk riskOfOnly(Batch batch, BigDecimal unitsPerDay) {
        return ExpiryRiskCalculator.risksOf(List.of(batch), unitsPerDay, TODAY).get(0);
    }

    private static Batch batch(Long id, int remaining, int expiresInDays) {
        return new Batch(id, 1L, 20, remaining, TODAY.plusDays(expiresInDays),
                Instant.parse("2026-11-20T15:00:00Z"), new BigDecimal("2000"), null, null, 0L);
    }
}
