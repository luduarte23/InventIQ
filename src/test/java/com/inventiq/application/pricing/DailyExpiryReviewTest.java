package com.inventiq.application.pricing;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.inventiq.domain.model.Alert;
import com.inventiq.domain.model.AlertType;
import com.inventiq.domain.model.AuditAction;
import com.inventiq.domain.model.AuditLog;
import com.inventiq.domain.model.Batch;
import java.math.BigDecimal;
import java.util.List;
import org.junit.jupiter.api.Test;

/** Revisión diaria de vencimientos (B13) con repositorios falsos: sin Spring ni base de datos. */
class DailyExpiryReviewTest {

    private final PricingScenario store = new PricingScenario();

    // ---------- US-04 escenario 1 ----------

    @Test
    void us04Scenario1_theReviewPutsADiscountAccordingToExpiryAndSalesRate() {
        store.perishable(1L, "Producto A");
        store.sold(1L, 30);                       // 1 por día
        Batch batch = store.batch(1L, 15, 10);    // 15 unidades, vence en 10 días: 5 en riesgo

        List<DiscountApplied> changes = store.review();

        assertEquals(1, changes.size());
        assertEquals(batch.getId(), changes.get(0).batchId());
        assertEquals(0, changes.get(0).previousPercent().signum());
        assertEquals(new BigDecimal("5"), changes.get(0).newPercent());
        assertEquals(new BigDecimal("5"), store.percentOf(batch));
        assertTrue(store.openAlerts().isEmpty());
    }

    @Test
    void everyAutomaticDiscountIsAuditedBySystemWithItsReasons() {
        store.perishable(1L, "Producto A");
        store.sold(1L, 30);
        Batch batch = store.batch(1L, 15, 10);

        store.review();

        AuditLog entry = store.audit().get(0);
        assertEquals(AuditAction.DISCOUNT_APPLIED, entry.action());
        assertEquals("Batch", entry.entityType());
        assertEquals(batch.getId(), entry.entityId());
        assertNull(entry.actorUserId());
        assertEquals("Automático: de 0 % a 5 %; 5 de 15 unidades en riesgo, vence en 10 días", entry.details());
    }

    @Test
    void theCostOfTheBatchLimitsTheDiscountAndTheAuditSaysSo() {
        store.perishable(1L, "Producto A");
        store.sold(1L, 30);
        Batch batch = store.batch(1L, 10, PricingScenario.TODAY, "3600.00");   // margen 10 %

        store.review();

        assertEquals(new BigDecimal("10"), store.percentOf(batch));
        assertTrue(store.audit().get(0).details().contains("la escala daba 22 %, se limitó"));
    }

    @Test
    void repeatingTheReviewTheSameDayChangesNothing() {
        store.perishable(1L, "Producto A");
        store.sold(1L, 30);
        store.batch(1L, 15, 10);
        store.review();

        assertTrue(store.review().isEmpty());
        assertEquals(1, store.audit().size());
    }

    @Test
    void theDiscountIsRecalculatedEveryDayAndGoesBackToZeroWithoutRisk() {
        store.perishable(1L, "Producto A");
        store.sold(1L, 30);
        Batch batch = store.batch(1L, 15, 10);
        store.review();

        store.sold(1L, 30);   // ahora se venden 2 por día: las 15 alcanzan a venderse
        List<DiscountApplied> changes = store.review();

        assertEquals(1, changes.size());
        assertEquals(0, store.percentOf(batch).signum());
    }

    @Test
    void aSecondBatchOfTheSameProductCountsTheSalesOfTheFirstOne() {
        store.perishable(1L, "Producto A");
        store.sold(1L, 30);
        store.batch(1L, 6, 8);
        Batch second = store.batch(1L, 10, 10);   // por separado no tendría riesgo

        store.review();

        assertEquals(new BigDecimal("10"), store.percentOf(second));   // 6 de 10 en riesgo, 10 días
    }

    // ---------- US-04 escenario 2 ----------

    @Test
    void us04Scenario2_withoutHistoryThereIsAnAlertAndNoAutomaticDiscount() {
        store.perishable(2L, "Producto B");
        Batch batch = store.batch(2L, 15, 10);

        assertTrue(store.review().isEmpty());

        assertEquals(0, store.percentOf(batch).signum());
        assertEquals(1, store.openAlerts().size());
        Alert alert = store.openAlerts().get(0);
        assertEquals(AlertType.EXPIRING_WITHOUT_SALES_HISTORY, alert.getType());
        assertTrue(alert.isAbout("Batch", batch.getId()));
        assertTrue(alert.getMessage().contains("Producto B"));
        assertTrue(alert.getMessage().contains("14/12/2026"));
    }

    @Test
    void theAlertIsNotDuplicatedWhileItIsOpen() {
        store.perishable(2L, "Producto B");
        store.batch(2L, 15, 10);

        store.review();
        store.review();

        assertEquals(1, store.openAlerts().size());
    }

    @Test
    void resolvingTheAlertWithoutDecidingBringsItBackTheNextDay() {
        store.perishable(2L, "Producto B");
        store.batch(2L, 15, 10);
        store.review();
        Alert alert = store.openAlerts().get(0);
        alert.resolve();
        store.alerts.save(alert);

        store.review();

        assertEquals(1, store.openAlerts().size());
    }

    // ---------- Qué lotes se revisan ----------

    @Test
    void theHorizonIncludesItsLastDayAndNothingBeyond() {
        store.perishable(2L, "Producto B");
        Batch lastDay = store.batch(2L, 5, 30);
        store.batch(2L, 5, 31);

        store.review();

        assertEquals(1, store.openAlerts().size());
        assertTrue(store.openAlerts().get(0).isAbout("Batch", lastDay.getId()));
    }

    @Test
    void expiredBatchesAreIgnoredAndTheOnesThatExpireTodayAreNot() {
        store.perishable(2L, "Producto B");
        store.batch(2L, 5, -1);
        Batch today = store.batch(2L, 5, 0);

        store.review();

        assertEquals(1, store.openAlerts().size());
        assertTrue(store.openAlerts().get(0).isAbout("Batch", today.getId()));
    }

    @Test
    void inactiveAndNonPerishableProductsAreIgnored() {
        store.product(3L, "Retirado", true, false);
        store.product(4L, "Detergente", false, true);
        store.batch(3L, 5, 5);
        store.batch(4L, 5, 5);

        assertTrue(store.review().isEmpty());
        assertTrue(store.openAlerts().isEmpty());
    }
}
