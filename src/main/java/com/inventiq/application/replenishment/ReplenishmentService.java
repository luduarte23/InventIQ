/*
 * Click nbfs://nbhost/SystemFileSystem/Templates/Licenses/license-default.txt to change this license
 * Click nbfs://nbhost/SystemFileSystem/Templates/Classes/Interface.java to edit this template
 */
// ReplenishmentService.java
package com.inventiq.application.replenishment;

import com.inventiq.domain.model.PurchaseOrder;
import java.math.BigDecimal;
import java.util.List;

public interface ReplenishmentService {

    /** FR-03: actualiza Product.reorderPoint. Devuelve los ids de los productos actualizados. */
    List<Long> recalculateReorderPoints();

    /** FR-04: un DRAFT por proveedor + uno "por revisar". También lo invoca el scheduler. */
    List<PurchaseOrder> generateDraftOrders();

    /** Pone al día los borradores abiertos para un producto que se acaba de editar. */
    List<PurchaseOrder> refreshDraftsFor(Long productId);

    /** FR-05: solo sugiere. Para aceptar, la UI llama a PurchasingService.updateOrderLines (§6.4.1). */
    List<OrderLineSuggestion> suggestMoqCompletion(Long orderId);

    /** FR-06 */
    BudgetResult prioritizeUnderBudget(List<Long> draftOrderIds, BigDecimal availableBudget);

    /**
     * Análisis completo: recalcula los ROP, genera los borradores y reparte el presupuesto
     * semanal entre los borradores abiertos. La pantalla y la tarea programada llaman a este.
     */
    ReplenishmentSummary runReplenishmentAnalysis();

    /** Estado de reabastecimiento de cada producto activo, para la pantalla del motor. */
    List<ReorderStatus> reorderOverview();
}
