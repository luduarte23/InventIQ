package com.inventiq.domain.rules;

import com.inventiq.domain.model.Batch;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.LocalDate;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.List;

/**
 * Cuántas unidades de cada lote se van a vencer si se siguen vendiendo al ritmo actual (FR-07).
 * Java puro: sin Spring y sin JPA.
 *
 * Con un solo lote es la fórmula de los acuerdos (§5.5):
 *   unidades en riesgo = max(0, restantes - ceil(unidades por día * días que quedan))
 *
 * Con varios lotes, la venta es FIFO: primero se gasta el que vence antes. Por eso a cada lote solo
 * le quedan las ventas que no se llevaron los lotes anteriores. Si se calculara cada uno por
 * separado, las mismas ventas se contarían dos veces y el riesgo saldría menor que el real.
 */
public final class ExpiryRiskCalculator {

    private ExpiryRiskCalculator() {
        // Solo tiene métodos estáticos.
    }

    /**
     * Riesgo de cada lote vendible con fecha de vencimiento, en orden FIFO.
     * Se ignoran los vencidos, los agotados y los que no vencen.
     */
    public static List<ExpiryRisk> risksOf(List<Batch> productBatches, BigDecimal unitsPerDay,
                                           LocalDate today) {
        if (unitsPerDay.signum() < 0) {
            throw new IllegalArgumentException("unitsPerDay no puede ser negativo");
        }

        // 1. Los lotes que se pueden vender y vencen, en el orden en que los gasta la venta.
        List<Batch> expiring = new ArrayList<>();
        for (Batch batch : productBatches) {
            if (batch.hasExpirationDate() && !batch.isDepleted() && !batch.isExpired(today)) {
                expiring.add(batch);
            }
        }
        expiring.sort(FifoAllocator::compareFifo);

        // 2. Repartir las ventas esperadas: cada lote toma lo que dejaron los anteriores.
        List<ExpiryRisk> risks = new ArrayList<>();
        long takenByEarlierBatches = 0;
        for (Batch batch : expiring) {
            int days = (int) ChronoUnit.DAYS.between(today, batch.getExpirationDate());
            long available = Math.max(0, expectedSales(unitsPerDay, days) - takenByEarlierBatches);
            int sold = (int) Math.min(batch.getQuantityRemaining(), available);

            risks.add(new ExpiryRisk(batch, days, batch.getQuantityRemaining() - sold));
            takenByEarlierBatches += sold;
        }
        return risks;
    }

    /** Unidades del producto que se espera vender en esos días, redondeadas hacia arriba. */
    private static long expectedSales(BigDecimal unitsPerDay, int days) {
        return unitsPerDay.multiply(BigDecimal.valueOf(days))
                .setScale(0, RoundingMode.CEILING)
                .longValue();
    }
}
