package com.inventiq.application.replenishment;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.inventiq.domain.model.Batch;
import com.inventiq.domain.model.Product;
import com.inventiq.domain.model.Sale;
import com.inventiq.domain.model.SaleItem;
import com.inventiq.domain.model.Supplier;
import com.inventiq.domain.port.BatchRepository;
import com.inventiq.domain.port.ProductRepository;
import com.inventiq.domain.port.SaleRepository;
import com.inventiq.domain.port.SupplierRepository;
import com.inventiq.domain.port.UserRepository;
import java.math.BigDecimal;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.transaction.annotation.Transactional;

/**
 * Rendimiento del análisis completo (recálculo, borradores y presupuesto) con 1.000 productos
 * con historial, contra la base H2 real del perfil de pruebas. Falla en el CI si tarda más de
 * 1,5 segundos, la meta del requisito de rendimiento.
 */
@SpringBootTest
@Transactional
class ReplenishmentPerformanceTest {

    private static final int PRODUCTS = 1000;
    private static final long GOAL_MILLIS = 1500;

    @Autowired private ReplenishmentService service;
    @Autowired private SupplierRepository suppliers;
    @Autowired private ProductRepository products;
    @Autowired private BatchRepository batches;
    @Autowired private SaleRepository sales;
    @Autowired private UserRepository users;

    @Test
    void theAnalysisOfAThousandProductsTakesLessThanTheGoal() {
        Long supplierId = suppliers.save(new Supplier(null, "Proveedor de rendimiento",
                "+573001119999", 2, null, null, true)).getId();
        Instant yesterday = Instant.now().minus(1, ChronoUnit.DAYS);
        List<SaleItem> items = new ArrayList<>();
        // Cada producto vendió 30 ayer (1 por día) y le queda 1 unidad; su ROP será 4, así que
        // todos necesitan pedido y el análisis hace todo el trabajo.
        for (int i = 0; i < PRODUCTS; i++) {
            Long productId = products.save(new Product(null, "P" + i, "Producto " + i,
                    new BigDecimal("3000"), new BigDecimal("2300"), false, supplierId, 2, 0, true,
                    null)).getId();
            Long batchId = batches.save(new Batch(null, productId, 31, 1, null, yesterday,
                    new BigDecimal("2300"), null, null, null)).getId();
            items.add(new SaleItem(null, null, productId, batchId, 30, new BigDecimal("3000"), null));
        }
        Long cashier = users.findByUsername("cajero").orElseThrow().getId();
        sales.save(new Sale(null, cashier, yesterday, yesterday, items));

        long start = System.nanoTime();
        ReplenishmentSummary summary = service.runReplenishmentAnalysis();
        long millis = (System.nanoTime() - start) / 1_000_000;

        System.out.println("[NFR-01] Análisis de " + PRODUCTS + " productos: " + millis + " ms");
        assertEquals(PRODUCTS, summary.drafts().get(0).getLines().size());
        assertTrue(millis < GOAL_MILLIS, "El análisis tardó " + millis + " ms; la meta es "
                + GOAL_MILLIS + " ms");
    }
}
