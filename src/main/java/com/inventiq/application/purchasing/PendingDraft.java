package com.inventiq.application.purchasing;

import java.math.BigDecimal;

/**
 * Un borrador que espera la aprobación del administrador.
 * needsBudgetDecision: fuera del presupuesto o bajo el mínimo; se puede continuar o aplazar.
 * belowMinimum: no llega al mínimo del proveedor, así que no se aprueba directo.
 */
public record PendingDraft(Long orderId, String supplierName, int productCount, BigDecimal totalCost,
                           boolean needsBudgetDecision, boolean belowMinimum) {
}