package com.inventiq.application.notification;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.inventiq.application.pricing.DiscountApplied;
import com.inventiq.application.replenishment.BudgetResult;
import com.inventiq.application.replenishment.ReplenishmentSummary;
import com.inventiq.application.purchasing.DatabaseAlertService;
import com.inventiq.domain.model.Alert;
import com.inventiq.domain.model.AlertType;
import com.inventiq.domain.model.PurchaseOrder;
import com.inventiq.domain.model.Settings;
import com.inventiq.domain.port.MessageNotifier;
import com.inventiq.domain.port.NotificationResult;
import com.inventiq.fakes.InMemoryAlertRepository;
import com.inventiq.fakes.InMemorySettingsRepository;
import java.math.BigDecimal;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.List;
import org.junit.jupiter.api.Test;

/** Los resúmenes diarios al administrador (A16), sin Spring ni base de datos. */
class AdminSummaryServiceTest {

    private static final LocalDate DAY = LocalDate.of(2026, 12, 5);
    private static final String ADMIN = "+573001234567";

    private final InMemorySettingsRepository settings =
            new InMemorySettingsRepository(Settings.withDefaults(new BigDecimal("500000.00"), ADMIN));
    private final InMemoryAlertRepository alertRepository = new InMemoryAlertRepository();
    private final DatabaseAlertService alerts = new DatabaseAlertService(alertRepository,
            Clock.fixed(Instant.parse("2026-12-05T11:00:00Z"), ZoneOffset.UTC));
    private final RecordingNotifier notifier = new RecordingNotifier();
    private final AdminSummaryService summary =
            new AdminSummaryService(notifier, settings, alertRepository, alerts);

    /** Notificador de prueba: guarda lo último que se envió y puede simular un fallo. */
    private static class RecordingNotifier implements MessageNotifier {
        String number;
        String body;
        boolean fail;

        @Override
        public NotificationResult send(String whatsappNumber, String text) {
            number = whatsappNumber;
            body = text;
            return fail ? NotificationResult.failed("número no unido al sandbox") : NotificationResult.ok("id-1");
        }
    }

    private static List<DiscountApplied> changes(int count) {
        return java.util.stream.LongStream.rangeClosed(1, count)
                .mapToObj(id -> new DiscountApplied(id, BigDecimal.ZERO, new BigDecimal("20")))
                .toList();
    }

    @Test
    void sendsTheSummaryToTheAdminNumber() {
        alerts.raise(AlertType.PRODUCT_WITHOUT_SUPPLIER, "Producto sin proveedor", "Product", 7L);

        boolean sent = summary.sendExpiryReviewSummary(DAY, changes(2));

        assertTrue(sent);
        assertEquals(ADMIN, notifier.number);
        assertTrue(notifier.body.contains("05/12/2026"), notifier.body);
        assertTrue(notifier.body.contains("2 lotes cambiaron de descuento"), notifier.body);
        assertTrue(notifier.body.contains("Alertas pendientes: 1"), notifier.body);
    }

    @Test
    void withNothingToReportItSendsNothing() {
        boolean sent = summary.sendExpiryReviewSummary(DAY, List.of());

        assertFalse(sent);
        assertNull(notifier.body);
    }

    @Test
    void pendingAlertsAloneAreWorthASummary() {
        alerts.raise(AlertType.PRODUCT_WITHOUT_SUPPLIER, "Producto sin proveedor", "Product", 7L);

        assertTrue(summary.sendExpiryReviewSummary(DAY, List.of()));
        assertTrue(notifier.body.contains("Alertas pendientes: 1"), notifier.body);
    }

    @Test
    void aFailedSendBecomesAnAlertForTheAdmin() {
        notifier.fail = true;

        boolean sent = summary.sendExpiryReviewSummary(DAY, changes(1));

        assertFalse(sent);
        List<Alert> open = alertRepository.findUnresolved();
        assertEquals(1, open.size());
        assertEquals(AlertType.NOTIFICATION_FAILED, open.get(0).getType());
        assertTrue(open.get(0).getMessage().contains("número no unido al sandbox"));
    }

    @Test
    void aFailureEveryDayDoesNotFillTheInboxWithAlerts() {
        notifier.fail = true;

        summary.sendExpiryReviewSummary(DAY, changes(1));
        summary.sendExpiryReviewSummary(DAY.plusDays(1), changes(1));

        long failures = alertRepository.findUnresolved().stream()
                .filter(alert -> alert.getType() == AlertType.NOTIFICATION_FAILED)
                .count();
        assertEquals(1, failures);
    }

    // ---------- Resumen de reabastecimiento (A16, parte 2) ----------

    private static ReplenishmentSummary analysis(int newDrafts, int funded, int deferred, String totalFunded) {
        List<PurchaseOrder> drafts = java.util.stream.IntStream.range(0, newDrafts)
                .mapToObj(i -> PurchaseOrder.draft((long) i + 1, Instant.parse("2026-12-12T11:10:00Z")))
                .toList();
        List<Long> fundedIds = java.util.stream.LongStream.rangeClosed(1, funded).boxed().toList();
        List<Long> deferredIds = java.util.stream.LongStream.rangeClosed(100, 99L + deferred).boxed().toList();
        return new ReplenishmentSummary(4, drafts, new BudgetResult(fundedIds, deferredIds, new BigDecimal(totalFunded)));
    }

    @Test
    void sendsTheReplenishmentSummaryWithDraftsAndBudget() {
        boolean sent = summary.sendReplenishmentSummary(DAY, analysis(3, 2, 1, "380000.00"));

        assertTrue(sent);
        assertEquals(ADMIN, notifier.number);
        assertTrue(notifier.body.contains("reabastecimiento del 05/12/2026"), notifier.body);
        assertTrue(notifier.body.contains("Borradores creados o ampliados: 3"), notifier.body);
        assertTrue(notifier.body.contains("entran 2 pedidos por $ 380000.00 y se aplazan 1"), notifier.body);
    }

    @Test
    void withoutNewDraftsTheReplenishmentSummaryIsNotSent() {
        boolean sent = summary.sendReplenishmentSummary(DAY, analysis(0, 2, 1, "380000.00"));

        assertFalse(sent);
        assertNull(notifier.body);
    }

    @Test
    void aFailedReplenishmentSummaryBecomesAnAlert() {
        notifier.fail = true;

        assertFalse(summary.sendReplenishmentSummary(DAY, analysis(1, 1, 0, "90000.00")));

        List<Alert> open = alertRepository.findUnresolved();
        assertEquals(1, open.size());
        assertEquals(AlertType.NOTIFICATION_FAILED, open.get(0).getType());
        assertTrue(open.get(0).getMessage().contains("reabastecimiento"), open.get(0).getMessage());
    }
}
