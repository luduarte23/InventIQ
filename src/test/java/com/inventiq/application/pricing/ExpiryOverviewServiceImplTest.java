package com.inventiq.application.pricing;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.inventiq.domain.model.Batch;
import java.math.BigDecimal;
import java.util.List;
import org.junit.jupiter.api.Test;

/** Datos de la pantalla de vencimientos (B14), sin Spring ni base de datos. */
class ExpiryOverviewServiceImplTest {

    private final PricingScenario store = new PricingScenario();
    private final ExpiryOverviewServiceImpl overview = new ExpiryOverviewServiceImpl(store.products,
            store.batches, store.sales, store.settings, store.clock());

    @Test
    void itListsThePerishableBatchesOfTheHorizonStartingWithTheOneThatExpiresFirst() {
        store.perishable(1L, "Yogur");
        store.product(3L, "Retirado", true, false);
        store.product(4L, "Detergente", false, true);
        Batch later = store.batch(1L, 5, 20);
        Batch sooner = store.batch(1L, 5, 3);
        store.batch(1L, 5, 31);    // fuera del horizonte de 30 días
        store.batch(1L, 5, -2);    // vencido
        store.batch(3L, 5, 5);     // producto inactivo
        store.batch(4L, 5, 5);     // no perecedero

        List<Long> ids = overview.expiringBatches().stream().map(ExpiryStatus::batchId).toList();

        assertEquals(List.of(sooner.getId(), later.getId()), ids);
    }

    @Test
    void theBatchesThatNeedADecisionComeFirst() {
        store.perishable(1L, "Yogur");
        store.sold(1L, 30);
        store.perishable(2L, "Bocadillo");
        Batch withHistory = store.batch(1L, 5, 3);
        Batch withoutHistory = store.batch(2L, 5, 20);

        List<Long> ids = overview.expiringBatches().stream().map(ExpiryStatus::batchId).toList();

        assertEquals(List.of(withoutHistory.getId(), withHistory.getId()), ids);
    }

    @Test
    void aBatchWithHistoryShowsItsRiskAndTheDiscountOfTheRule() {
        store.perishable(1L, "Yogur");
        store.sold(1L, 30);
        Batch batch = store.batch(1L, 15, 10);
        store.review();

        ExpiryStatus row = overview.batch(batch.getId());

        assertEquals(10, row.daysToExpire());
        assertEquals(5, row.unitsAtRisk());
        assertEquals("5 %", row.discountText());
        assertEquals("5 %", row.automaticText());
        assertEquals("Automático", row.origin());
        assertEquals(new BigDecimal("3800.00"), row.priceWithDiscount());
        assertFalse(row.needsDecision());
    }

    @Test
    void aBatchWithoutHistoryNeedsADecisionUntilTheAdministratorTakesIt() {
        store.perishable(2L, "Bocadillo");
        Batch batch = store.batch(2L, 15, 10);

        ExpiryStatus before = overview.batch(batch.getId());
        assertNull(before.unitsAtRisk());
        assertEquals("—", before.automaticText());
        assertEquals("Sin descuento", before.origin());
        assertTrue(before.needsDecision());

        store.discounts.setManualDiscount(batch.getId(), BigDecimal.ZERO, PricingScenario.ADMIN);

        ExpiryStatus after = overview.batch(batch.getId());
        assertEquals("Manual", after.origin());
        assertFalse(after.needsDecision());
    }

    @Test
    void aManualDiscountBelowCostIsMarked() {
        store.perishable(2L, "Bocadillo");                 // precio 4.000, costo 3.000
        Batch batch = store.batch(2L, 15, 10);

        store.discounts.setManualDiscount(batch.getId(), new BigDecimal("25"), PricingScenario.ADMIN);
        assertFalse(overview.batch(batch.getId()).soldBelowCost());

        store.discounts.setManualDiscount(batch.getId(), new BigDecimal("26"), PricingScenario.ADMIN);
        assertTrue(overview.batch(batch.getId()).soldBelowCost());
    }

    @Test
    void aBatchThatCannotHaveADiscountIsRejected() {
        store.perishable(1L, "Yogur");

        assertThrows(IllegalArgumentException.class, () -> overview.batch(999L));
        assertThrows(IllegalArgumentException.class, () -> overview.batch(store.batch(1L, 5, -1).getId()));
        assertThrows(IllegalArgumentException.class, () -> overview.batch(store.batch(1L, 0, 5).getId()));
        assertThrows(IllegalArgumentException.class,
                () -> overview.batch(store.batch(1L, 5, null, "3000.00").getId()));
    }
}
