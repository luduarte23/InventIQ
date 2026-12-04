package com.inventiq.application.pricing;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.inventiq.domain.model.AuditAction;
import com.inventiq.domain.model.AuditLog;
import com.inventiq.domain.model.Batch;
import java.math.BigDecimal;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

/** Decisión del administrador sobre un lote (B14, US-04 esc. 2), sin Spring ni base de datos. */
class ManualDiscountTest {

    private final PricingScenario store = new PricingScenario();
    private Batch batch;

    @BeforeEach
    void setUp() {
        store.perishable(2L, "Producto B");
        batch = store.batch(2L, 15, 10);
        store.review();   // sin historial: deja la alerta abierta
    }

    @Test
    void theAdministratorSetsADiscountAndTheAlertIsClosed() {
        store.discounts.setManualDiscount(batch.getId(), new BigDecimal("12.5"), PricingScenario.ADMIN);

        assertEquals(new BigDecimal("12.50"), store.percentOf(batch));
        assertTrue(store.openAlerts().isEmpty());
    }

    @Test
    void theDecisionIsAuditedWithTheNameOfWhoTookIt() {
        store.discounts.setManualDiscount(batch.getId(), new BigDecimal("30"), PricingScenario.ADMIN);

        AuditLog entry = store.audit().get(0);
        assertEquals(AuditAction.DISCOUNT_APPLIED, entry.action());
        assertEquals(PricingScenario.ADMIN, entry.actorUserId());
        assertEquals("Manual: de 0 % a 30 %", entry.details());
    }

    @Test
    void continuingWithoutADiscountAlsoClosesTheAlertAndDoesNotComeBack() {
        store.discounts.setManualDiscount(batch.getId(), BigDecimal.ZERO, PricingScenario.ADMIN);

        store.review();   // al día siguiente

        assertEquals(0, store.percentOf(batch).signum());
        assertTrue(store.openAlerts().isEmpty());
        assertEquals("Manual: el administrador decidió no descontar (antes 0 %)", store.audit().get(0).details());
    }

    @Test
    void theDailyReviewNeverOverwritesAManualDecision() {
        store.discounts.setManualDiscount(batch.getId(), new BigDecimal("40"), PricingScenario.ADMIN);
        store.sold(2L, 30);   // ya hay historial: la escala daría 5 %

        assertTrue(store.review().isEmpty());
        assertEquals(new BigDecimal("40.00"), store.percentOf(batch));
    }

    @Test
    void theAdministratorCanGoBackToTheAutomaticDiscount() {
        store.discounts.setManualDiscount(batch.getId(), new BigDecimal("40"), PricingScenario.ADMIN);
        store.sold(2L, 30);

        store.discounts.resumeAutomaticDiscount(batch.getId(), PricingScenario.ADMIN);
        assertEquals(new BigDecimal("40.00"), store.percentOf(batch));   // hasta la próxima revisión
        store.review();

        assertEquals(new BigDecimal("5"), store.percentOf(batch));
    }

    @Test
    void onlyTheAlertOfThatBatchIsClosed() {
        Batch other = store.batch(2L, 8, 20);
        store.review();

        store.discounts.setManualDiscount(batch.getId(), BigDecimal.TEN, PricingScenario.ADMIN);

        assertEquals(1, store.openAlerts().size());
        assertTrue(store.openAlerts().get(0).isAbout("Batch", other.getId()));
    }

    // ---------- Validaciones ----------

    @ParameterizedTest
    @ValueSource(strings = {"-0.01", "100.01"})
    void thePercentageMustBeBetweenZeroAndOneHundred(String percent) {
        assertThrows(IllegalArgumentException.class, () -> store.discounts.setManualDiscount(
                batch.getId(), new BigDecimal(percent), PricingScenario.ADMIN));
        assertEquals(1, store.openAlerts().size());
    }

    @Test
    void thePercentageIsRequired() {
        assertThrows(IllegalArgumentException.class,
                () -> store.discounts.setManualDiscount(batch.getId(), null, PricingScenario.ADMIN));
    }

    @Test
    void theBatchMustExist() {
        assertRejected(999L, "no existe");
    }

    @Test
    void anExpiredBatchIsRejected() {
        assertRejected(store.batch(2L, 5, -1).getId(), "ya venció");
    }

    @Test
    void aDepletedBatchIsRejected() {
        assertRejected(store.batch(2L, 0, 5).getId(), "ya no tiene unidades");
    }

    @Test
    void aBatchThatDoesNotExpireIsRejected() {
        assertRejected(store.batch(2L, 5, null, "3000.00").getId(), "no vence");
    }

    @Test
    void aBatchWithAutomaticDiscountCannotGoBackToAutomatic() {
        assertThrows(IllegalArgumentException.class,
                () -> store.discounts.resumeAutomaticDiscount(batch.getId(), PricingScenario.ADMIN));
        assertFalse(batch.isManualDiscount());
    }

    private void assertRejected(Long batchId, String reason) {
        IllegalArgumentException error = assertThrows(IllegalArgumentException.class,
                () -> store.discounts.setManualDiscount(batchId, BigDecimal.TEN, PricingScenario.ADMIN));
        assertTrue(error.getMessage().contains(reason), error.getMessage());
    }
}
