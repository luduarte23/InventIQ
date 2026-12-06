package com.inventiq.fakes;

import java.time.LocalDate;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

import com.inventiq.domain.model.Batch;
import com.inventiq.domain.port.BatchRepository;

/** Repositorio falso de lotes: guarda todo en una lista. Solo para pruebas. */
public class InMemoryBatchRepository implements BatchRepository {

    private final List<Batch> batches = new ArrayList<>();

    /** Lotes con unidades y no vencidos. No los ordena: el orden FIFO lo pone FifoAllocator. */
    @Override
    public List<Batch> findAvailableByProduct(Long productId, LocalDate today) {
        List<Batch> available = new ArrayList<>();
        for (Batch batch : batches) {
            if (batch.getProductId().equals(productId) && batch.getQuantityRemaining() > 0
                    && !batch.isExpired(today)) {
                available.add(batch);
            }
        }
        return available;
    }

    @Override
    public Optional<Batch> findById(Long id) {
        for (Batch batch : batches) {
            if (batch.getId().equals(id)) {
                return Optional.of(batch);
            }
        }
        return Optional.empty();
    }

    
    @Override
    public Batch save(Batch batch) {
        Batch saved = batch;
        if (batch.getId() == null) {
            long nextId = batches.stream().mapToLong(Batch::getId).max().orElse(0) + 1;
            saved = new Batch(nextId, batch.getProductId(), batch.getQuantityReceived(),
                    batch.getQuantityRemaining(), batch.getExpirationDate(), batch.getReceivedAt(),
                    batch.getUnitCost(), batch.getDiscountPercent(), batch.getPurchaseOrderId(),
                    batch.getVersion(), batch.isManualDiscount());
        }
        if (!batches.contains(saved)) {
            batches.add(saved);
        }
        return saved;
    }

    /** Suma de unidades de los lotes con unidades y no vencidos, como el repositorio real. */
    @Override
    public int availableStock(Long productId, LocalDate today) {
        int total = 0;
        for (Batch batch : findAvailableByProduct(productId, today)) {
            total += batch.getQuantityRemaining();
        }
        return total;
    }

    /** Lotes con unidades que vencen antes de 'limit' (también los ya vencidos), como el repositorio real. */
    @Override
    public List<Batch> findExpiringBefore(LocalDate limit) {
        List<Batch> expiring = new ArrayList<>();
        for (Batch batch : batches) {
            if (batch.hasExpirationDate() && batch.getExpirationDate().isBefore(limit)
                    && !batch.isDepleted()) {
                expiring.add(batch);
            }
        }
        return expiring;
    }

    /** Stock vendible por producto: lotes con unidades y sin vencer. */
    @Override
    public Map<Long, Integer> availableStockByProduct(LocalDate today) {
        Map<Long, Integer> stock = new HashMap<>();
        for (Batch batch : batches) {
            if (batch.getQuantityRemaining() > 0 && !batch.isExpired(today)) {
                stock.merge(batch.getProductId(), batch.getQuantityRemaining(), Integer::sum);
            }
        }
        return stock;
    }
}
