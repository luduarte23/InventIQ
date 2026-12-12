package com.inventiq.web.replenishment;

import com.inventiq.application.Pesos;
import com.inventiq.application.replenishment.OrderLineSuggestion;
import com.inventiq.application.replenishment.ReorderStatus;
import com.inventiq.domain.model.PurchaseOrder;
import java.math.BigDecimal;
import java.util.List;
import java.util.Map;

/**
 * Un borrador listo para mostrar: proveedor, líneas en texto, total, sugerencias de pedido
 * mínimo y si quedó aplazado porque no cabe en el presupuesto.
 */
public record DraftView(Long orderId, String supplier, List<String> lines, BigDecimal total,
                        List<String> moqSuggestions, boolean deferred) {

    /** Arma la vista con los nombres que trae el resumen de productos (por id). */
    static DraftView of(PurchaseOrder order, Map<Long, ReorderStatus> rows,
                        List<OrderLineSuggestion> moq, boolean deferred) {
        String supplier = order.isNeedsReview() ? "Por revisar (sin proveedor)"
                : rows.get(order.getLines().get(0).getProductId()).supplierName();
        List<String> lines = order.getLines().stream()
                .map(l -> l.getQuantityOrdered() + " x " + rows.get(l.getProductId()).name()).toList();
        List<String> suggestions = moq.stream().map(s -> s.suggestedQuantity() + " x "
                + rows.get(s.productId()).name() + " por " + Pesos.format(s.lineCost())).toList();
        return new DraftView(order.getId(), supplier, lines, order.getTotalCost(), suggestions, deferred);
    }
}
