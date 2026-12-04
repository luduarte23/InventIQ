package com.inventiq.application.pricing;

import com.inventiq.domain.model.SaleItem;
import java.math.BigDecimal;
import java.time.LocalDate;

/**
 * Una fila de la pantalla de vencimientos: el lote, su riesgo y su descuento vigente.
 *
 * @param unitsAtRisk      unidades que no se alcanzan a vender; null si no hay historial de ventas
 * @param discountPercent  descuento que se cobra hoy
 * @param automaticPercent lo que daría la regla hoy; null si no hay historial
 * @param manual           true si el descuento vigente lo decidió el administrador
 */
public record ExpiryStatus(Long batchId, Long productId, String barcode, String productName,
                           int unitsRemaining, LocalDate expirationDate, int daysToExpire,
                           Integer unitsAtRisk, BigDecimal listPrice, BigDecimal unitCost,
                           BigDecimal discountPercent, BigDecimal automaticPercent, boolean manual) {

    /** El precio que cobra hoy el POS por este lote. */
    public BigDecimal priceWithDiscount() {
        return SaleItem.priceAfterDiscount(listPrice, discountPercent);
    }

    public boolean hasHistory() {
        return unitsAtRisk != null;
    }

    /** Sin historial y sin respuesta del administrador: es el caso de US-04 esc. 2. */
    public boolean needsDecision() {
        return !hasHistory() && !manual;
    }

    /** Solo puede pasar con un descuento manual: el automático se limita al costo. */
    public boolean soldBelowCost() {
        return priceWithDiscount().compareTo(unitCost) < 0;
    }

    /** "Manual", "Automático" o "Sin descuento": de dónde salió el descuento vigente. */
    public String origin() {
        if (manual) {
            return "Manual";
        }
        return discountPercent.signum() > 0 ? "Automático" : "Sin descuento";
    }

    /** "12.5 %" y no "12.50 %". */
    public String discountText() {
        return text(discountPercent);
    }

    /** Lo que daría la regla hoy, o un guion si no hay historial. */
    public String automaticText() {
        return automaticPercent == null ? "—" : text(automaticPercent);
    }

    private static String text(BigDecimal percent) {
        return percent.stripTrailingZeros().toPlainString() + " %";
    }
}
