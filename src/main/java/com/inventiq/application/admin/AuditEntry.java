package com.inventiq.application.admin;

import java.time.LocalDateTime;

import com.inventiq.domain.model.AuditAction;

/**
 * Una decisión de la auditoría lista para mostrar (D9, FR-11): la fecha ya en la hora local,
 * el nombre de quien la tomó ("Sistema" si fue el motor) y los nombres en español.
 */
public record AuditEntry(
        Long id,
        LocalDateTime when,
        String actor,
        AuditAction action,
        String entityType,
        Long entityId,
        String details) {

    /** Nombre de quien decide cuando la acción no tiene usuario: la hizo el motor. */
    public static final String SYSTEM = "Sistema";

    public String actionLabel() {
        return labelOf(action);
    }

    public String entityLabel() {
        return entityLabelOf(entityType);
    }

    /** Lo que se muestra en la columna Entidad: "Pedido #4"; los parámetros son uno solo, sin número. */
    public String entityName() {
        return "Settings".equals(entityType) ? entityLabel() : entityLabel() + " #" + entityId;
    }

    public boolean bySystem() {
        return SYSTEM.equals(actor);
    }

    /**
     * Nombre en español de cada acción. El switch no tiene default a propósito: si alguien
     * agrega una acción a AuditAction, esto deja de compilar hasta que le ponga su nombre.
     */
    public static String labelOf(AuditAction action) {
        return switch (action) {
            case ROP_RECALCULATED -> "Punto de reorden recalculado";
            case DRAFT_ORDER_CREATED -> "Borrador de pedido creado";
            case MOQ_SUGGESTION_MADE -> "Sugerencia para el pedido mínimo";
            case ORDER_DEFERRED_BY_BUDGET -> "Pedido aplazado por presupuesto";
            case DISCOUNT_APPLIED -> "Descuento aplicado";
            case ORDER_APPROVED -> "Pedido aprobado";
            case ORDER_RECEIVED -> "Pedido recibido";
            case ORDER_CANCELLED -> "Pedido cancelado";
            case STOCK_ADJUSTED -> "Stock ajustado";
            case SETTINGS_CHANGED -> "Parámetros cambiados";
        };
    }

    /** Nombre en español del tipo de entidad; si no se conoce, el nombre tal cual. */
    public static String entityLabelOf(String entityType) {
        return switch (entityType) {
            case "Product" -> "Producto";
            case "PurchaseOrder" -> "Pedido";
            case "Batch" -> "Lote";
            case "Settings" -> "Parámetros";
            default -> entityType;
        };
    }
}