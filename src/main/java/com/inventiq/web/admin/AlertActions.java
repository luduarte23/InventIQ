package com.inventiq.web.admin;

import org.springframework.stereotype.Component;

import com.inventiq.domain.model.Alert;
import com.inventiq.domain.model.AlertType;
import com.inventiq.web.layout.EntityLinks;

/**
 * Alertas accionables (D12): el nombre de cada tipo en español y el botón que lleva a la
 * pantalla donde se arregla el problema. El inicio lo usa con ${@alertActions...}.
 */
@Component("alertActions")
public class AlertActions {

    private final EntityLinks links;

    public AlertActions(EntityLinks links) {
        this.links = links;
    }

    /** Sin default: si alguien agrega un tipo de alerta, esto no compila hasta darle nombre. */
    /** Color de la tarjeta y de su etiqueta: rojo si hay plata o mercancía en riesgo, ámbar si no. */
    public String tone(AlertType type) {
        return switch (type) {
            case EXPIRING_WITHOUT_SALES_HISTORY, NOTIFICATION_FAILED -> "rojo";
            default -> "ambar";
        };
    }

    public String label(AlertType type) {
        return switch (type) {
            case PRODUCT_WITHOUT_SUPPLIER -> "Producto sin proveedor";
            case ORDER_BELOW_MOQ_NO_BUDGET -> "Pedido bajo el mínimo sin presupuesto";
            case EXPIRING_WITHOUT_SALES_HISTORY -> "Por vencer sin historial de ventas";
            case NOTIFICATION_FAILED -> "WhatsApp no enviado";
            case LOW_STOCK -> "Stock bajo";
        };
    }

    /** Adónde lleva el botón, o null si la alerta no apunta a nada que se pueda abrir. */
    public String link(Alert alert) {
        if (alert.getType() == AlertType.LOW_STOCK && "Product".equals(alert.getRelatedEntityType())) {
            return "/stock/" + alert.getRelatedEntityId();
        }
        return links.of(alert.getRelatedEntityType(), alert.getRelatedEntityId());
    }

    /** El texto del botón dice qué se va a hacer allá. */
    public String button(Alert alert) {
        return switch (alert.getType()) {
            case PRODUCT_WITHOUT_SUPPLIER -> "Asignar proveedor";
            case ORDER_BELOW_MOQ_NO_BUDGET -> "Decidir pedido";
            case EXPIRING_WITHOUT_SALES_HISTORY -> "Decidir descuento";
            case NOTIFICATION_FAILED -> "Settings".equals(alert.getRelatedEntityType())
                    ? "Corregir número" : "Ver pedido";
            case LOW_STOCK -> "Ver stock";
        };
    }
}