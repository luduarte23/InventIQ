package com.inventiq.application.notification;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.inventiq.application.pricing.DiscountApplied;
import com.inventiq.application.purchasing.DatabaseAlertService;
import com.inventiq.domain.model.Alert;
import com.inventiq.domain.model.AlertType;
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

/** El resumen diario al administrador (A16), sin Spring ni base de datos. */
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
}