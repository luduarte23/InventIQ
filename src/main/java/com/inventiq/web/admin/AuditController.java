package com.inventiq.web.admin;

import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestParam;

import com.inventiq.application.admin.AuditQueryService;
import com.inventiq.domain.model.AuditAction;

/** Pantalla de auditoría (D9, FR-11): decisiones recientes con filtros. Solo delega en el servicio. */
@Controller
public class AuditController {

    private final AuditQueryService audit;

    public AuditController(AuditQueryService audit) {
        this.audit = audit;
    }

    /** Los filtros llegan en la dirección (?action=...&entityType=...); vacíos, no filtran. */
    @GetMapping("/audit")
    public String list(@RequestParam(required = false) AuditAction action,
                       @RequestParam(required = false) String entityType, Model model) {
        model.addAttribute("entries", audit.recentDecisions(action, entityType));
        model.addAttribute("actions", AuditAction.values());
        model.addAttribute("entityTypes", audit.entityTypes());
        model.addAttribute("selectedAction", action);
        model.addAttribute("selectedEntityType", entityType);
        model.addAttribute("maxEntries", AuditQueryService.MAX_ENTRIES);
        return "audit/list";
    }
}