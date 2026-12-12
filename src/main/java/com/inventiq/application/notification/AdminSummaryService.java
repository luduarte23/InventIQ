package com.inventiq.application.notification;

import com.inventiq.application.Pesos;
import com.inventiq.application.pricing.DiscountApplied;
import com.inventiq.application.replenishment.BudgetResult;
import com.inventiq.application.replenishment.ReplenishmentSummary;
import com.inventiq.domain.model.AlertType;
import com.inventiq.domain.model.Settings;
import com.inventiq.domain.port.AlertRepository;
import com.inventiq.domain.port.AlertService;
import com.inventiq.domain.port.MessageNotifier;
import com.inventiq.domain.port.NotificationResult;
import com.inventiq.domain.port.SettingsRepository;
import java.time.LocalDate;
import java.time.format.DateTimeFormatter;
import java.util.List;
import org.springframework.stereotype.Service;

/**
 * Resúmenes diarios por WhatsApp al administrador (A16). El Entregable 1 promete que el sistema
 * avisa sin que el administrador tenga que revisar la aplicación.
 *
 * Hay dos resúmenes, uno por cada tarea programada (A14):
 * - Vencimientos (06:00): descuentos que cambiaron y alertas pendientes.
 * - Reabastecimiento (06:10): borradores creados o ampliados y cómo quedó el presupuesto.
 *
 * Si no hay nada nuevo que contar no se envía nada. Si el envío falla, se crea la alerta
 * NOTIFICATION_FAILED (acuerdos §5.6); DatabaseAlertService no la repite mientras siga abierta.
 */
@Service
public class AdminSummaryService {

    private static final DateTimeFormatter DAY = DateTimeFormatter.ofPattern("dd/MM/yyyy");

    private final MessageNotifier notifier;
    private final SettingsRepository settings;
    private final AlertRepository alertRepository;
    private final AlertService alerts;

    public AdminSummaryService(MessageNotifier notifier, SettingsRepository settings,
                               AlertRepository alertRepository, AlertService alerts) {
        this.notifier = notifier;
        this.settings = settings;
        this.alertRepository = alertRepository;
        this.alerts = alerts;
    }

    /**
     * Resumen de la revisión diaria de vencimientos.
     *
     * @param day     el día revisado
     * @param changes los lotes cuyo descuento cambió en la revisión
     * @return true si se envió el mensaje; false si no había nada que contar o si falló
     */
    public boolean sendExpiryReviewSummary(LocalDate day, List<DiscountApplied> changes) {
        int pendingAlerts = alertRepository.findUnresolved().size();
        if (changes.isEmpty() && pendingAlerts == 0) {
            return false;
        }

        String text = "InventIQ · resumen del " + DAY.format(day) + "\n"
                + "- Descuentos por vencimiento: " + changes.size()
                + (changes.size() == 1 ? " lote cambió de descuento." : " lotes cambiaron de descuento.") + "\n"
                + "- Alertas pendientes: " + pendingAlerts + ". Revísalas en el inicio del administrador.";
        return send(text, "el resumen diario");
    }

    /**
     * Resumen del análisis diario de reabastecimiento (C13). Solo se envía si el análisis creó o
     * amplió algún borrador: si no hay nada nuevo para aprobar, no vale la pena el mensaje.
     *
     * @param day      el día del análisis
     * @param analysis el resultado de ReplenishmentService.runReplenishmentAnalysis()
     * @return true si se envió el mensaje; false si no había borradores nuevos o si falló
     */
    public boolean sendReplenishmentSummary(LocalDate day, ReplenishmentSummary analysis) {
        if (analysis.drafts().isEmpty()) {
            return false;
        }
        BudgetResult budget = analysis.budget();

        String text = "InventIQ · reabastecimiento del " + DAY.format(day) + "\n"
                + "- Borradores creados o ampliados: " + analysis.drafts().size() + ".\n"
                + "- Presupuesto semanal: entran " + budget.fundedOrderIds().size() + " pedidos por "
                + Pesos.format(budget.totalFunded()) + " y se aplazan " + budget.deferredOrderIds().size() + ".\n"
                + "Revísalos en Pedidos para aprobarlos.";
        return send(text, "el resumen de reabastecimiento");
    }

    /** Envía al WhatsApp del administrador; si falla, deja la alerta para que lo corrija en /settings. */
    private boolean send(String text, String what) {
        NotificationResult result = notifier.send(settings.get().getAdminWhatsappNumber(), text);
        if (!result.success()) {
            alerts.raise(AlertType.NOTIFICATION_FAILED,
                    "No se pudo enviar " + what + " al WhatsApp del administrador: " + result.errorMessage(),
                    "Settings", Settings.SINGLETON_ID);
            return false;
        }
        return true;
    }
}
