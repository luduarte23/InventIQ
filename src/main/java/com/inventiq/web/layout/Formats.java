package com.inventiq.web.layout;

import com.inventiq.application.Pesos;
import java.math.BigDecimal;

import org.springframework.stereotype.Component;

import com.inventiq.domain.model.OrderStatus;

/**
 * Formatos para las plantillas: pesos con separador de miles ("$ 351.100") y el estado del
 * pedido en español. Se usa como ${@formats.pesos(x)} y ${@formats.estado(s)}.
 */
@Component("formats")
public class Formats {

    public String pesos(BigDecimal value) {
        return Pesos.format(value);
    }

    public String estado(OrderStatus status) {
        return switch (status) {
            case DRAFT -> "Borrador";
            case APPROVED -> "Aprobado";
            case SENT -> "Enviado";
            case PARTIALLY_RECEIVED -> "Recibido en parte";
            case RECEIVED -> "Recibido";
            case CLOSED -> "Cerrado";
            case CANCELLED -> "Cancelado";
        };
    }

    /** Color de la etiqueta del estado. */
    public String tonoEstado(OrderStatus status) {
        return switch (status) {
            case DRAFT -> "gris";
            case APPROVED, SENT -> "indigo";
            case PARTIALLY_RECEIVED -> "ambar";
            case RECEIVED -> "verde";
            case CLOSED -> "";
            case CANCELLED -> "rojo";
        };
    }
}
