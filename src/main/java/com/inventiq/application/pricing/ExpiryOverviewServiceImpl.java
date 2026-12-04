package com.inventiq.application.pricing;

import com.inventiq.domain.model.Batch;
import com.inventiq.domain.model.Product;
import com.inventiq.domain.port.BatchRepository;
import com.inventiq.domain.port.ProductRepository;
import com.inventiq.domain.port.SaleRepository;
import com.inventiq.domain.port.SettingsRepository;
import com.inventiq.domain.rules.ExpiryDiscount;
import com.inventiq.domain.rules.ExpiryDiscountCalculator;
import java.time.Clock;
import java.time.LocalDate;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Optional;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** Arma la pantalla de vencimientos con la misma regla que usa la revisión diaria. */
@Service
public class ExpiryOverviewServiceImpl implements ExpiryOverviewService {

    private final ProductRepository products;
    private final BatchRepository batches;
    private final SettingsRepository settings;
    private final Clock clock;
    private final ProductVelocity velocity;

    public ExpiryOverviewServiceImpl(ProductRepository products, BatchRepository batches,
                                     SaleRepository sales, SettingsRepository settings, Clock clock) {
        this.products = products;
        this.batches = batches;
        this.settings = settings;
        this.clock = clock;
        this.velocity = new ProductVelocity(sales, settings, clock);
    }

    @Override
    @Transactional(readOnly = true)
    public List<ExpiryStatus> expiringBatches() {
        LocalDate today = LocalDate.now(clock);
        LocalDate limit = today.plusDays(settings.get().getExpiryReviewHorizonDays() + 1L);
        List<ExpiryStatus> rows = new ArrayList<>();
        for (Batch batch : batches.findExpiringBefore(limit)) {
            Product product = products.findById(batch.getProductId()).orElseThrow();
            if (!batch.isExpired(today) && product.isActive() && product.isPerishable()) {
                rows.add(statusOf(batch, product, today));
            }
        }
        rows.sort(Comparator.comparing(ExpiryStatus::needsDecision, Comparator.reverseOrder())
                .thenComparing(ExpiryStatus::expirationDate)
                .thenComparing(ExpiryStatus::productName));
        return rows;
    }

    @Override
    @Transactional(readOnly = true)
    public ExpiryStatus batch(Long batchId) {
        LocalDate today = LocalDate.now(clock);
        Batch batch = batches.findById(batchId)
                .orElseThrow(() -> new IllegalArgumentException("El lote " + batchId + " no existe"));
        if (!batch.hasExpirationDate() || batch.isExpired(today) || batch.isDepleted()) {
            throw new IllegalArgumentException("El lote " + batchId
                    + " no admite descuento: está vencido, agotado o no vence");
        }
        return statusOf(batch, products.findById(batch.getProductId()).orElseThrow(), today);
    }

    private ExpiryStatus statusOf(Batch batch, Product product, LocalDate today) {
        Optional<ExpiryDiscount> automatic = ExpiryDiscountCalculator.discountFor(batch,
                batches.findAvailableByProduct(product.getId(), today),
                velocity.of(product.getId()), product.getSalePrice(), today);
        return new ExpiryStatus(batch.getId(), product.getId(), product.getBarcode(), product.getName(),
                batch.getQuantityRemaining(), batch.getExpirationDate(),
                (int) ChronoUnit.DAYS.between(today, batch.getExpirationDate()),
                automatic.map(ExpiryDiscount::unitsAtRisk).orElse(null),
                product.getSalePrice(), batch.getUnitCost(), batch.getDiscountPercent(),
                automatic.map(ExpiryDiscount::percent).orElse(null), batch.isManualDiscount());
    }
}
