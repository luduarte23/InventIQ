package com.inventiq.web.admin;

import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.servlet.mvc.support.RedirectAttributes;

import com.inventiq.application.admin.AlertInboxService;
import com.inventiq.application.purchasing.PurchasingService;

/**
 * Inicio del administrador: borradores por aprobar (D13, NFR-02) y alertas sin resolver (D3).
 * Solo delega en los servicios.
 */
@Controller
public class AdminHomeController {

    private final AlertInboxService alerts;
    private final PurchasingService purchasing;

    public AdminHomeController(AlertInboxService alerts, PurchasingService purchasing) {
        this.alerts = alerts;
        this.purchasing = purchasing;
    }

    @GetMapping("/admin")
    public String home(Model model) {
        model.addAttribute("drafts", purchasing.pendingDrafts());
        model.addAttribute("alerts", alerts.unresolvedAlerts());
        return "admin/home";
    }
    
    /** Botón "marcar resuelta". Termina en redirect para que recargar la página no repita la acción. */
    @PostMapping("/admin/alerts/{id}/resolve")
    public String resolve(@PathVariable Long id, RedirectAttributes redirect) {
        try {
            alerts.resolve(id);
            redirect.addFlashAttribute("message", "Alerta marcada como resuelta.");
        } catch (IllegalArgumentException e) {
            redirect.addFlashAttribute("error", e.getMessage());
        }
        return "redirect:/admin";
    }
}