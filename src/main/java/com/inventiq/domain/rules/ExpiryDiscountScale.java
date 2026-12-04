package com.inventiq.domain.rules;

import java.math.BigDecimal;

/**
 * Escala de descuentos por vencimiento definida en B11 (decisión pendiente 5 de los acuerdos).
 * El porcentaje sube cuando quedan menos días y cuando es mayor la parte del lote en riesgo:
 *
 * <pre>
 *   Días que quedan   Riesgo hasta 1/3   Riesgo hasta 2/3   Riesgo mayor
 *   0 a 3                   15 %               20 %             22 %
 *   4 a 7                   10 %               15 %             20 %
 *   8 a 15                   5 %               10 %             15 %
 *   16 o más                 5 %                5 %             10 %
 * </pre>
 *
 * Sin unidades en riesgo no hay descuento. Cambiar la escala es cambiar solo esta tabla.
 */
public final class ExpiryDiscountScale {

    /** Último día de los tres primeros tramos; el cuarto es "16 o más". */
    private static final int[] LAST_DAY = {3, 7, 15};

    /** Filas: tramo de días. Columnas: riesgo bajo, medio y alto. */
    private static final int[][] PERCENT = {
        {15, 20, 22},
        {10, 15, 20},
        {5, 10, 15},
        {5, 5, 10},
    };

    private ExpiryDiscountScale() {
        // Solo tiene métodos estáticos.
    }

    /** Porcentaje de la escala, entre 0 y 22. */
    public static BigDecimal percentFor(int daysToExpire, int unitsAtRisk, int unitsRemaining) {
        if (daysToExpire < 0) {
            throw new IllegalArgumentException("daysToExpire no puede ser negativo: el lote ya venció");
        }
        if (unitsAtRisk < 0 || unitsAtRisk > unitsRemaining) {
            throw new IllegalArgumentException("unitsAtRisk debe estar entre 0 y unitsRemaining");
        }
        if (unitsAtRisk == 0) {
            return BigDecimal.ZERO;
        }
        return BigDecimal.valueOf(PERCENT[daysRow(daysToExpire)][riskColumn(unitsAtRisk, unitsRemaining)]);
    }

    private static int daysRow(int daysToExpire) {
        for (int row = 0; row < LAST_DAY.length; row++) {
            if (daysToExpire <= LAST_DAY[row]) {
                return row;
            }
        }
        return LAST_DAY.length;
    }

    /** Se compara multiplicando y no dividiendo: 5 de 15 es exactamente 1/3, sin redondeos. */
    private static int riskColumn(int unitsAtRisk, int unitsRemaining) {
        long tripled = 3L * unitsAtRisk;
        if (tripled <= unitsRemaining) {
            return 0;
        }
        return tripled <= 2L * unitsRemaining ? 1 : 2;
    }
}
