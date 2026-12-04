package com.inventiq.web.pricing;

import com.inventiq.application.pricing.DiscountService;
import com.inventiq.application.pricing.ExpiryOverviewService;
import com.inventiq.application.pricing.ExpiryStatus;
import com.inventiq.application.security.AuthenticatedUser;
import java.math.BigDecimal;
import java.time.Clock;
import java.time.LocalDate;
import java.util.List;
import org.springframework.dao.ConcurrencyFailureException;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.validation.BindingResult;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.ModelAttribute;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.servlet.mvc.support.RedirectAttributes;

/**
 * Pantalla de vencimientos (B14, FR-07): los lotes por vencer, la revisión a pedido y la decisión
 * manual de un lote. Solo el administrador: SecurityConfig cierra toda ruta nueva por defecto.
 *
 * /discounts/batches/{id} es la dirección a la que enlazan el lote en /stock y la alerta
 * EXPIRING_WITHOUT_SALES_HISTORY (D12).
 */
@Controller
public class DiscountController {

    static final String CONFLICT_MESSAGE =
            "El lote cambió mientras se guardaba (por ejemplo, por una venta). Intenta otra vez.";

    private final DiscountService discounts;
    private final ExpiryOverviewService overview;
    private final Clock clock;

    public DiscountController(DiscountService discounts, ExpiryOverviewService overview, Clock clock) {
        this.discounts = discounts;
        this.overview = overview;
        this.clock = clock;
    }

    @GetMapping("/discounts")
    public String list(Model model) {
        List<ExpiryStatus> rows = overview.expiringBatches();
        model.addAttribute("rows", rows);
        model.addAttribute("pending", rows.stream().filter(ExpiryStatus::needsDecision).count());
        return "discounts/list";
    }

    /** La misma revisión que corre sola a las 06:00, sin esperar a mañana. */
    @PostMapping("/discounts/review")
    public String review(RedirectAttributes redirect) {
        try {
            int changed = discounts.runDailyExpiryReview(LocalDate.now(clock)).size();
            redirect.addFlashAttribute("message", changed == 1
                    ? "Revisión terminada: 1 lote cambió de descuento."
                    : "Revisión terminada: " + changed + " lotes cambiaron de descuento.");
        } catch (ConcurrencyFailureException e) {
            redirect.addFlashAttribute("error", CONFLICT_MESSAGE);
        }
        return "redirect:/discounts";
    }

    @GetMapping("/discounts/batches/{batchId}")
    public String batch(@PathVariable Long batchId, Model model, RedirectAttributes redirect) {
        try {
            model.addAttribute("batch", overview.batch(batchId));
            return "discounts/batch";
        } catch (IllegalArgumentException e) {
            redirect.addFlashAttribute("error", e.getMessage());
            return "redirect:/discounts";
        }
    }

    /** Guarda el porcentaje que decidió el administrador; con 0 sigue sin descuento. */
    @PostMapping("/discounts/batches/{batchId}")
    public String setManual(@PathVariable Long batchId, @ModelAttribute DiscountForm form,
                            BindingResult binding, @AuthenticationPrincipal AuthenticatedUser user,
                            RedirectAttributes redirect) {
        if (binding.hasErrors()) {
            redirect.addFlashAttribute("error", "El descuento debe ser un número entre 0 y 100");
            return "redirect:/discounts/batches/" + batchId;
        }
        String message = form.getPercent() != null && form.getPercent().compareTo(BigDecimal.ZERO) == 0
                ? "El lote " + batchId + " sigue sin descuento."
                : "Descuento del lote " + batchId + " guardado.";
        return save(batchId, message, redirect,
                () -> discounts.setManualDiscount(batchId, form.getPercent(), user.userId()));
    }

    @PostMapping("/discounts/batches/{batchId}/automatic")
    public String resumeAutomatic(@PathVariable Long batchId,
                                  @AuthenticationPrincipal AuthenticatedUser user,
                                  RedirectAttributes redirect) {
        return save(batchId, "El lote " + batchId + " vuelve a descuento automático en la próxima revisión.",
                redirect, () -> discounts.resumeAutomaticDiscount(batchId, user.userId()));
    }

    /** Si sale bien vuelve a la lista con el mensaje; si no, al lote con el error. */
    private static String save(Long batchId, String message, RedirectAttributes redirect, Runnable action) {
        try {
            action.run();
            redirect.addFlashAttribute("message", message);
            return "redirect:/discounts";
        } catch (IllegalArgumentException e) {
            redirect.addFlashAttribute("error", e.getMessage());
        } catch (ConcurrencyFailureException e) {
            redirect.addFlashAttribute("error", CONFLICT_MESSAGE);
        }
        return "redirect:/discounts/batches/" + batchId;
    }
}
