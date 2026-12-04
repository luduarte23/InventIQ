package com.inventiq.domain.rules;

import com.inventiq.domain.model.Batch;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.LocalDate;
import java.util.List;
import java.util.Optional;

/**
 * Regla de descuentos por vencimiento (FR-07, US-04). Java puro: sin Spring y sin JPA.
 *
 * Junta tres decisiones: cuántas unidades están en riesgo (ExpiryRiskCalculator), qué porcentaje
 * les toca (ExpiryDiscountScale) y que el descuento automático nunca venda por debajo del costo
 * del lote. Un descuento mayor solo lo puede poner el administrador a mano.
 */
public final class ExpiryDiscountCalculator {

    private static final BigDecimal HUNDRED = new BigDecimal("100");

    private ExpiryDiscountCalculator() {
        // Solo tiene métodos estáticos.
    }

    /**
     * Descuento del lote según el ritmo de venta del producto.
     *
     * @param productBatches todos los lotes del producto: los que se venden antes cuentan
     * @param unitsPerDay    velocidad de SalesVelocityCalculator; vacía si no hubo ventas
     * @return vacío si el producto no tiene historial. Vacío no es 0 %: significa que el sistema no
     *         puede decidir y le pregunta al administrador (US-04 esc. 2)
     */
    public static Optional<ExpiryDiscount> discountFor(Batch batch, List<Batch> productBatches,
                                                       Optional<BigDecimal> unitsPerDay,
                                                       BigDecimal salePrice, LocalDate today) {
        if (unitsPerDay.isEmpty()) {
            return Optional.empty();
        }
        ExpiryRisk risk = riskOf(batch, productBatches, unitsPerDay.get(), today);
        BigDecimal scalePercent = ExpiryDiscountScale.percentFor(risk.daysToExpire(),
                risk.unitsAtRisk(), batch.getQuantityRemaining());
        BigDecimal percent = scalePercent.min(maxPercentAboveCost(salePrice, batch.getUnitCost()));
        return Optional.of(new ExpiryDiscount(risk.daysToExpire(), risk.unitsAtRisk(),
                scalePercent, percent));
    }

    /**
     * El mayor descuento, en porcentaje entero, que no vende por debajo del costo.
     * Con precio 1.000 y costo 780 es 22 %. Si el producto ya se vende al costo o a pérdida, es 0 %.
     */
    public static BigDecimal maxPercentAboveCost(BigDecimal salePrice, BigDecimal unitCost) {
        if (salePrice.signum() <= 0) {
            return BigDecimal.ZERO;
        }
        return salePrice.subtract(unitCost).multiply(HUNDRED)
                .divide(salePrice, 0, RoundingMode.FLOOR)
                .max(BigDecimal.ZERO);
    }

    private static ExpiryRisk riskOf(Batch batch, List<Batch> productBatches, BigDecimal unitsPerDay,
                                     LocalDate today) {
        return ExpiryRiskCalculator.risksOf(productBatches, unitsPerDay, today).stream()
                .filter(risk -> risk.batch().equals(batch))
                .findFirst()
                .orElseThrow(() -> new IllegalArgumentException("El lote " + batch.getId()
                        + " no se puede evaluar: está vencido, agotado o no vence"));
    }
}
