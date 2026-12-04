package com.inventiq.infrastructure.persistence;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.inventiq.domain.model.Batch;
import com.inventiq.domain.model.Product;
import com.inventiq.infrastructure.persistence.adapter.BatchRepositoryAdapter;
import com.inventiq.infrastructure.persistence.adapter.ProductRepositoryAdapter;
import jakarta.persistence.EntityManager;
import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.data.jpa.test.autoconfigure.DataJpaTest;
import org.springframework.context.annotation.Import;

/** El descuento manual del lote (migración V3) y los lotes por vencer, contra H2 con Flyway. */
@DataJpaTest
@Import({ProductRepositoryAdapter.class, BatchRepositoryAdapter.class})
class BatchDiscountPersistenceTest {

    private static final LocalDate TODAY = LocalDate.of(2026, 12, 4);

    @Autowired private ProductRepositoryAdapter products;
    @Autowired private BatchRepositoryAdapter batches;
    @Autowired private EntityManager entityManager;

    private Long productId;

    @BeforeEach
    void setUp() {
        productId = products.save(new Product(null, "7702001000012", "Yogur de fresa", new BigDecimal("3200"),
                new BigDecimal("2100"), true, null, 0, 0, true, null)).getId();
    }

    @Test
    void aBatchStartsWithAutomaticDiscount() {
        Long id = newBatch(5, 10).getId();
        reloadFromDatabase();

        assertFalse(batches.findById(id).orElseThrow().isManualDiscount());
    }

    @Test
    void theManualDecisionSurvivesInTheDatabase() {
        Batch batch = newBatch(5, 10);
        batch.setManualDiscount(new BigDecimal("12.50"));
        batches.save(batch);
        reloadFromDatabase();

        Batch read = batches.findById(batch.getId()).orElseThrow();

        assertTrue(read.isManualDiscount());
        assertEquals(new BigDecimal("12.50"), read.getDiscountPercent());
    }

    @Test
    void findExpiringBeforeExcludesTheLimitDayAndDepletedBatches() {
        Batch inside = newBatch(5, 29);
        newBatch(5, 30);   // vence justo el día límite: queda por fuera
        newBatch(0, 10);   // agotado
        reloadFromDatabase();

        assertEquals(List.of(inside), batches.findExpiringBefore(TODAY.plusDays(30)));
    }

    private Batch newBatch(int remaining, int expiresInDays) {
        return batches.save(new Batch(null, productId, 10, remaining, TODAY.plusDays(expiresInDays),
                Instant.parse("2026-11-20T15:00:00Z"), new BigDecimal("2100"), null, null, null));
    }

    private void reloadFromDatabase() {
        entityManager.flush();
        entityManager.clear();
    }
}
