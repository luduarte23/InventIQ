package com.inventiq.web.pos;

import java.math.BigDecimal;

/**
 * DTO de salida: una línea tal como la ve el cajero en la pantalla. Lleva el nombre del
 * producto (el SaleItem del dominio solo tiene su id) y nada interno como el lote o el costo.
 *
 * @param listPrice       precio de lista del producto, antes del descuento (B15)
 * @param discountPercent descuento del lote del que salió la unidad; 0 si no tiene
 * @param unitPrice       precio que se cobra, ya con el descuento
 */
public record SaleLineView(String productName, int quantity, BigDecimal listPrice,
                           BigDecimal discountPercent, BigDecimal unitPrice, BigDecimal subtotal) {

    public boolean hasDiscount() {
        return discountPercent.signum() > 0;
    }

    /** "20 %" o "7.5 %": sin los ceros de la base de datos (20.00). */
    public String discountText() {
        return discountPercent.stripTrailingZeros().toPlainString() + " %";
    }
}
