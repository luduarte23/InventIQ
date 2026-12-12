package com.inventiq.web.layout;

import java.math.BigDecimal;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import org.junit.jupiter.api.Test;

import com.inventiq.domain.model.OrderStatus;

/** Formatos de las plantillas: pesos y estados del pedido. Prueba simple, sin Spring. */
class FormatsTest {

    private final Formats formats = new Formats();

    @Test
    void pesosUseThousandSeparatorsAndNoCents() {
        assertEquals("$ 351.100", formats.pesos(new BigDecimal("351100.00")));
        assertEquals("$ 2.101", formats.pesos(new BigDecimal("2100.50")));
        assertEquals("$ 0", formats.pesos(BigDecimal.ZERO));
        assertEquals("", formats.pesos(null));
    }

    @Test
    void everyOrderStatusHasASpanishLabel() {
        assertEquals("Borrador", formats.estado(OrderStatus.DRAFT));
        assertEquals("Recibido en parte", formats.estado(OrderStatus.PARTIALLY_RECEIVED));
        assertEquals("Cancelado", formats.estado(OrderStatus.CANCELLED));
        for (OrderStatus status : OrderStatus.values()) {
            assertFalse(formats.estado(status).isBlank());
        }
        assertEquals("rojo", formats.tonoEstado(OrderStatus.CANCELLED));
        assertEquals("verde", formats.tonoEstado(OrderStatus.RECEIVED));
    }
}
