/*
 * Click nbfs://nbhost/SystemFileSystem/Templates/Licenses/license-default.txt to change this license
 * Click nbfs://nbhost/SystemFileSystem/Templates/Classes/Interface.java to edit this template
 */
// SaleRepository.java
package com.inventiq.domain.port;

import com.inventiq.domain.model.Sale;
import java.time.Instant;
import java.util.Map;
import java.util.Optional;

public interface SaleRepository {
    Sale save(Sale sale);
    /** Unidades vendidas del producto desde 'since' (para la velocidad de ventas, §5.1). */
    int unitsSoldSince(Long productId, Instant since);
    /** Lo mismo para todos los productos en una sola consulta: id del producto y unidades. */
    Map<Long, Integer> unitsSoldSinceByProduct(Instant since);

    // Propuesta A2: la necesitan SalesService.scan(saleId, ...) y finishSale(saleId) (§6.2).
    Optional<Sale> findById(Long id);

    /** Parte B: borra una venta abierta y sus ítems (la usa SalesService.cancelSale). */
    void delete(Long id);
}
