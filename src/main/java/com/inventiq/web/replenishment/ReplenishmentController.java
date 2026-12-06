package com.inventiq.web.replenishment;

import com.inventiq.application.replenishment.ReorderStatus;
import com.inventiq.application.replenishment.ReplenishmentService;
import com.inventiq.application.replenishment.ReplenishmentSummary;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.servlet.mvc.support.RedirectAttributes;

/** Pantalla del motor de reabastecimiento: solo delega en el servicio y muestra el resultado. */
@Controller
public class ReplenishmentController {

    private final ReplenishmentService service;

    public ReplenishmentController(ReplenishmentService service) {
        this.service = service;
    }

    /** Estado de cada producto: stock, velocidad, punto de reorden y cuánto pedir. */
    @GetMapping("/replenishment")
    public String show(Model model) {
        List<ReorderStatus> rows = service.reorderOverview();
        model.addAttribute("rows", rows);
        model.addAttribute("toOrder", rows.stream().filter(ReorderStatus::needsReorder).count());
        return "replenishment/index";
    }

    /**
     * Botón "Generar borradores": corre el análisis completo (el mismo de la tarea programada)
     * y muestra cada borrador con sus sugerencias de pedido mínimo y si quedó aplazado por
     * presupuesto. Termina en redirect para que recargar la página no repita la acción.
     */
    @PostMapping("/replenishment/drafts")
    public String generateDrafts(RedirectAttributes redirect) {
        ReplenishmentSummary summary = service.runReplenishmentAnalysis();
        Map<Long, ReorderStatus> rows = service.reorderOverview().stream()
                .collect(Collectors.toMap(ReorderStatus::productId, row -> row));
        List<DraftView> drafts = summary.drafts().stream()
                .map(order -> DraftView.of(order, rows, service.suggestMoqCompletion(order.getId()),
                        summary.budget().deferredOrderIds().contains(order.getId())))
                .toList();
        redirect.addFlashAttribute("message", summary.describe());
        redirect.addFlashAttribute("drafts", drafts);
        return "redirect:/replenishment";
    }
}
