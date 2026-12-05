package com.inventiq.application.notification;

import com.inventiq.application.pricing.DiscountApplied;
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
 * Resumen diario por WhatsApp al administrador (A16). El Entregable 1 promete que el sistema
 * avisa sin que el administrador tenga que revisar la aplicación.
 *
 * Parte 1: resultado de la revisión de vencimientos y alertas pendientes. Cuando exista
 * runReplenishmentAnalysis() (C13), el resumen sumará los borradores creados y los pedidos
 * aplazados por presupuesto.
 *
 * Si no hay nada que contar no envía nada. Si el envío falla, crea la alerta NOTIFICATION_FAILED
 * (acuerdos §5.6); DatabaseAlertService no la repite mientras siga abierta.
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
     * Envía el resumen de la revisión diaria de vencimientos.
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

        NotificationResult result = notifier.send(settings.get().getAdminWhatsappNumber(), text);
        if (!result.success()) {
            alerts.raise(AlertType.NOTIFICATION_FAILED,
                    "No se pudo enviar el resumen diario al WhatsApp del administrador: " + result.errorMessage(),
                    "Settings", Settings.SINGLETON_ID);
            return false;
        }
        return true;
    }
}
