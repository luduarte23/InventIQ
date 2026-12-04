package com.inventiq.domain.rules;

import com.inventiq.domain.model.Batch;

/**
 * Riesgo de que un lote se venza en la góndola.
 *
 * @param daysToExpire días que le quedan; 0 si vence hoy
 * @param unitsAtRisk  unidades que, al ritmo de venta actual, no se alcanzan a vender
 */
public record ExpiryRisk(Batch batch, int daysToExpire, int unitsAtRisk) {
}
