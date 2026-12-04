package com.inventiq.application.pricing;

import java.util.List;

/** Lo que ve el administrador en la pantalla de vencimientos (B14). Solo consulta: no cambia nada. */
public interface ExpiryOverviewService {

    /**
     * Lotes perecederos con unidades que vencen dentro del horizonte. Primero los que esperan la
     * decisión del administrador y después, el que vence antes.
     */
    List<ExpiryStatus> expiringBatches();

    /**
     * Un lote con fecha de vencimiento, esté o no dentro del horizonte.
     *
     * @throws IllegalArgumentException si no existe, no vence, ya venció o está agotado
     */
    ExpiryStatus batch(Long batchId);
}
