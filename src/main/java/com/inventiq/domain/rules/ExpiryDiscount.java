package com.inventiq.domain.rules;

import java.math.BigDecimal;

/**
 * Descuento que la regla decide para un lote, con los datos que lo explican (para la auditoría).
 *
 * @param scalePercent lo que dice la escala por días y riesgo
 * @param percent      lo que se aplica: el de la escala, o menos si vendería por debajo del costo
 */
public record ExpiryDiscount(int daysToExpire, int unitsAtRisk, BigDecimal scalePercent,
                             BigDecimal percent) {

    /** true si la escala pedía más descuento del que permite el costo del lote. */
    public boolean limitedByCost() {
        return percent.compareTo(scalePercent) < 0;
    }
}
