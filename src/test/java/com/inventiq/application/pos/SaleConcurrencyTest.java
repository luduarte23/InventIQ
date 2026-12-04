package com.inventiq.application.pos;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.inventiq.domain.model.Batch;
import com.inventiq.domain.model.Product;
import com.inventiq.domain.model.exception.InsufficientStockException;
import com.inventiq.domain.port.BatchRepository;
import com.inventiq.domain.port.ProductRepository;
import com.inventiq.domain.port.UserRepository;
import java.math.BigDecimal;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.Callable;
import java.util.concurrent.CyclicBarrier;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;

/**
 * Dos cajeros venden el mismo lote a la vez (B16): nunca hay stock negativo ni un error, y cada
 * unidad vendida queda en una venta. Usa una base propia porque los dos hilos necesitan
 * transacciones reales: con @Transactional en la prueba no verían los datos del otro.
 */
@SpringBootTest(properties = "spring.datasource.url=jdbc:h2:mem:concurrencia;DB_CLOSE_DELAY=-1")
class SaleConcurrencyTest {

    private static final String BARCODE = "7700000000016";
    private static final int ROUNDS = 10;

    @Autowired private SalesService service;
    @Autowired private ProductRepository products;
    @Autowired private BatchRepository batches;
    @Autowired private UserRepository users;
    @Autowired private JdbcTemplate jdbc;

    private final ExecutorService cashiers = Executors.newFixedThreadPool(2);
    private Long productId;
    private Long firstSale;
    private Long secondSale;

    @BeforeEach
    void setUp() {
        jdbc.update("delete from sale_items");
        jdbc.update("delete from sales");
        jdbc.update("delete from batches");
        jdbc.update("delete from products");
        productId = products.save(new Product(null, BARCODE, "Yogur de fresa", new BigDecimal("3200"),
                new BigDecimal("2100"), true, null, 0, 0, true, null)).getId();
        Long cashierId = users.findByUsername("cajero").orElseThrow().getId();
        firstSale = service.startSale(cashierId).getId();
        secondSale = service.startSale(cashierId).getId();
    }

    @AfterEach
    void tearDown() {
        cashiers.shutdownNow();
    }

    @Test
    void twoCashiersSellingTheSameBatchNeverLoseUnitsNorSeeAnError() throws Exception {
        Long batchId = newBatch(2 * ROUNDS + 5);

        for (int round = 0; round < ROUNDS; round++) {
            for (Future<ScanResult> scan : scanAtTheSameTime()) {
                scan.get();   // si un cajero hubiera recibido un error, aquí falla la prueba
            }
        }

        assertEquals(5, batches.findById(batchId).orElseThrow().getQuantityRemaining());
        assertEquals(2 * ROUNDS, unitsInSales());
    }

    @Test
    void theLastUnitIsSoldOnlyOnce() throws Exception {
        Long batchId = newBatch(1);

        int sold = 0;
        List<Throwable> errors = new ArrayList<>();
        for (Future<ScanResult> scan : scanAtTheSameTime()) {
            try {
                scan.get();
                sold++;
            } catch (ExecutionException e) {
                errors.add(e.getCause());
            }
        }

        // Uno vende; el otro recibe el mensaje normal de stock insuficiente, no un error técnico.
        assertEquals(1, sold);
        assertEquals(1, errors.size());
        assertInstanceOf(InsufficientStockException.class, errors.get(0));
        assertEquals(0, batches.findById(batchId).orElseThrow().getQuantityRemaining());
        assertEquals(1, unitsInSales());
    }

    @Test
    void cancellingWhileTheOtherCashierSellsKeepsTheStockConsistent() throws Exception {
        Long batchId = newBatch(20);
        service.scan(firstSale, BARCODE, 4);

        CyclicBarrier start = new CyclicBarrier(2);
        Future<Boolean> cancel = cashiers.submit(() -> {
            start.await();
            service.cancelSale(firstSale);
            return true;
        });
        Future<ScanResult> scan = cashiers.submit(scanning(secondSale, start));

        assertTrue(cancel.get());
        scan.get();
        assertEquals(19, batches.findById(batchId).orElseThrow().getQuantityRemaining());
        assertEquals(1, unitsInSales());
    }

    /** Los dos cajeros escanean una unidad al mismo tiempo, cada uno en su propia venta. */
    private List<Future<ScanResult>> scanAtTheSameTime() {
        CyclicBarrier start = new CyclicBarrier(2);
        return List.of(cashiers.submit(scanning(firstSale, start)),
                cashiers.submit(scanning(secondSale, start)));
    }

    private Callable<ScanResult> scanning(Long saleId, CyclicBarrier start) {
        return () -> {
            start.await();   // ninguno empieza hasta que los dos estén listos
            return service.scan(saleId, BARCODE, 1);
        };
    }

    private Long newBatch(int quantity) {
        return batches.save(new Batch(null, productId, quantity, quantity, null,
                Instant.parse("2026-11-01T15:00:00Z"), new BigDecimal("2100"), BigDecimal.ZERO,
                null, null)).getId();
    }

    private int unitsInSales() {
        return jdbc.queryForObject("select coalesce(sum(quantity), 0) from sale_items", Integer.class);
    }
}
