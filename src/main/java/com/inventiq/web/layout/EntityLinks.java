package com.inventiq.web.layout;

import org.springframework.stereotype.Component;

import com.inventiq.application.admin.AuditEntry;
import com.inventiq.domain.model.AuditAction;

/**
 * La pantalla donde se ve o se corrige cada entidad. Las plantillas lo usan con
 * ${@entityLinks.of(tipo, id)}; así las direcciones viven en la capa web y no en los servicios.
 * Devuelve null cuando no hay pantalla, y la plantilla muestra solo el texto.
 */
@Component("entityLinks")
public class EntityLinks {

    public String of(String entityType, Long entityId) {
        if (entityType == null || entityId == null) {
            return null;
        }
        return switch (entityType) {
            case "Product" -> "/products/" + entityId + "/edit";
            case "PurchaseOrder" -> "/orders/" + entityId;
            case "Batch" -> "/discounts/batches/" + entityId;
            case "Settings" -> "/settings";
            default -> null;
        };
    }

    /**
     * Enlace de una decisión de la auditoría. Un ajuste de stock puede ser de un lote que no
     * vence, y la pantalla de descuentos no lo abre: ese no lleva enlace.
     */
    public String forAudit(AuditEntry entry) {
        if (entry.action() == AuditAction.STOCK_ADJUSTED) {
            return null;
        }
        return of(entry.entityType(), entry.entityId());
    }
}