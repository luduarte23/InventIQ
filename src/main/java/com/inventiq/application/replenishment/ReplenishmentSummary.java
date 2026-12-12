package com.inventiq.application.replenishment;

import com.inventiq.application.Pesos;
import com.inventiq.domain.model.PurchaseOrder;
import java.util.List;

/**
 * Resultado de un análisis completo de reabastecimiento. Lo usan la pantalla, la tarea
 * programada y el resumen diario al administrador.
 *
 * @param updatedReorderPoints productos cuyo punto de reorden cambió
 * @param drafts               borradores creados o ampliados en este análisis
 * @param budget               qué borradores abiertos caben en el presupuesto y cuáles se aplazan
 */
public record ReplenishmentSummary(int updatedReorderPoints, List<PurchaseOrder> drafts,
                                   BudgetResult budget) {

    public ReplenishmentSummary {
        drafts = List.copyOf(drafts);
    }

    /** Texto corto para el administrador, en la pantalla o por WhatsApp. */
    public String describe() {
        return updatedReorderPoints + " puntos de reorden actualizados, " + drafts.size()
                + " borradores creados o ampliados. Presupuesto: entran "
                + budget.fundedOrderIds().size() + " pedidos por " + Pesos.format(budget.totalFunded())
                + " y se aplazan " + budget.deferredOrderIds().size() + ".";
    }
}
