/*
 * Click nbfs://nbhost/SystemFileSystem/Templates/Licenses/license-default.txt to change this license
 * Click nbfs://nbhost/SystemFileSystem/Templates/Classes/Interface.java to edit this template
 */
// DiscountService.java
package com.inventiq.application.pricing;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;

public interface DiscountService {

    /**
     * Lo invoca el scheduler a diario (§7) y el botón "Revisar ahora". Recalcula el descuento de los
     * lotes perecederos que vencen dentro del horizonte; a los que no tienen historial de ventas les
     * crea la alerta EXPIRING_WITHOUT_SALES_HISTORY. No toca los que decidió el administrador.
     *
     * @return solo los lotes cuyo descuento cambió
     */
    List<DiscountApplied> runDailyExpiryReview(LocalDate today);

    /**
     * Respuesta del administrador a la alerta de US-04 esc. 2: un porcentaje, o 0 para seguir sin
     * descuento. Cierra la alerta del lote y la revisión diaria ya no lo cambia.
     *
     * @throws IllegalArgumentException si el lote no existe, ya venció, está agotado o no vence, o si
     *         el porcentaje no está entre 0 y 100
     */
    void setManualDiscount(Long batchId, BigDecimal percent, Long adminUserId);

    /** Parte B: deshace la decisión manual. La próxima revisión vuelve a calcular el descuento. */
    void resumeAutomaticDiscount(Long batchId, Long adminUserId);
}
