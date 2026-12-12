package com.inventiq.web.admin;

import java.time.Instant;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import org.junit.jupiter.api.Test;

import com.inventiq.domain.model.Alert;
import com.inventiq.domain.model.AlertType;
import com.inventiq.web.layout.EntityLinks;

/** Alertas accionables (D12): cada alerta lleva a donde se arregla. Prueba simple, sin Spring. */
class AlertActionsTest {

    private static final Instant NOW = Instant.parse("2026-12-10T15:00:00Z");

    private final AlertActions actions = new AlertActions(new EntityLinks());

    private static Alert alert(AlertType type, String entityType, Long entityId) {
        return Alert.raise(type, "mensaje", entityType, entityId, NOW);
    }

    @Test
    void aProductWithoutSupplierOpensItsEditForm() {
        Alert alert = alert(AlertType.PRODUCT_WITHOUT_SUPPLIER, "Product", 7L);

        assertEquals("/products/7/edit", actions.link(alert));
        assertEquals("Asignar proveedor", actions.button(alert));
    }

    @Test
    void aBatchWithoutSalesHistoryOpensTheManualDiscount() {
        Alert alert = alert(AlertType.EXPIRING_WITHOUT_SALES_HISTORY, "Batch", 9L);

        assertEquals("/discounts/batches/9", actions.link(alert));
        assertEquals("Decidir descuento", actions.button(alert));
    }

    @Test
    void anOrderBelowTheMinimumOpensTheOrder() {
        Alert alert = alert(AlertType.ORDER_BELOW_MOQ_NO_BUDGET, "PurchaseOrder", 4L);

        assertEquals("/orders/4", actions.link(alert));
        assertEquals("Decidir pedido", actions.button(alert));
    }

    @Test
    void aFailedWhatsappOpensTheOrderOrTheSettings() {
        Alert order = alert(AlertType.NOTIFICATION_FAILED, "PurchaseOrder", 4L);
        Alert summary = alert(AlertType.NOTIFICATION_FAILED, "Settings", 1L);

        assertEquals("/orders/4", actions.link(order));
        assertEquals("Ver pedido", actions.button(order));
        assertEquals("/settings", actions.link(summary));
        assertEquals("Corregir número", actions.button(summary));
    }

    @Test
    void lowStockOpensTheStockOfTheProduct() {
        Alert alert = alert(AlertType.LOW_STOCK, "Product", 7L);

        assertEquals("/stock/7", actions.link(alert));
        assertEquals("Ver stock", actions.button(alert));
    }

    @Test
    void aGeneralAlertHasNoLink() {
        assertNull(actions.link(alert(AlertType.LOW_STOCK, null, null)));
        assertNull(actions.link(alert(AlertType.NOTIFICATION_FAILED, null, null)));
    }

    @Test
    void everyAlertTypeHasASpanishName() {
        for (AlertType type : AlertType.values()) {
            assertFalse(actions.label(type).contains("_"), type + " no tiene nombre");
        }
    }

    @Test
    void expiringBatchesAndFailedMessagesAreRedTheRestAmber() {
        assertEquals("rojo", actions.tone(AlertType.EXPIRING_WITHOUT_SALES_HISTORY));
        assertEquals("rojo", actions.tone(AlertType.NOTIFICATION_FAILED));
        assertEquals("ambar", actions.tone(AlertType.LOW_STOCK));
    }
}
