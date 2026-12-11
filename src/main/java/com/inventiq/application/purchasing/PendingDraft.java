package com.inventiq.application.purchasing;

import java.math.BigDecimal;

/**
 * Un borrador que espera la aprobación del administrador.
 * needsBudgetDecision: no se aprueba directo; antes hay que continuar o aplazar.
 */
public record PendingDraft(Long orderId, String supplierName, int productCount, BigDecimal totalCost,
                           boolean needsBudgetDecision) {
}