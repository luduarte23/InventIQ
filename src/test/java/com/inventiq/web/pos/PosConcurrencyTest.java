package com.inventiq.web.pos;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;

import com.inventiq.application.security.AuthenticatedUser;
import com.inventiq.domain.model.Batch;
import com.inventiq.domain.model.Product;
import com.inventiq.domain.model.Role;
import com.inventiq.domain.port.BatchRepository;
import com.inventiq.domain.port.ProductRepository;
import com.inventiq.domain.port.UserRepository;
import com.inventiq.support.TestUsers;
import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;
import java.util.concurrent.Callable;
import java.util.concurrent.CyclicBarrier;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.mock.web.MockHttpSession;
import org.springframework.test.web.servlet.MockMvc;

/**
 * El mismo choque de SaleConcurrencyTest, pero entrando por /pos/scan como dos cajas reales.
 * Importa probarlo por HTTP porque en una petición web Spring mantiene abierto el EntityManager
 * (open-in-view): el reintento tiene que leer el lote otra vez y no el que quedó en memoria.
 */
@SpringBootTest(properties = "spring.datasource.url=jdbc:h2:mem:concurrenciaweb;DB_CLOSE_DELAY=-1")
@AutoConfigureMockMvc
class PosConcurrencyTest {

    private static final String BARCODE = "7700000000023";
    private static final int ROUNDS = 10;

    @Autowired private MockMvc mockMvc;
    @Autowired private ProductRepository products;
    @Autowired private BatchRepository batches;
    @Autowired private UserRepository users;

    private final ExecutorService registers = Executors.newFixedThreadPool(2);
    private AuthenticatedUser cashier;
    private Long batchId;

    @BeforeEach
    void setUp() {
        cashier = new AuthenticatedUser(users.findByUsername("cajero").orElseThrow().getId(),
                "cajero", Role.CASHIER);
        Long productId = products.save(new Product(null, BARCODE, "Kumis 200 g", new BigDecimal("2800"),
                new BigDecimal("1900"), true, null, 0, 0, true, null)).getId();
        batchId = batches.save(new Batch(null, productId, 25, 25, null,
                Instant.parse("2026-11-01T15:00:00Z"), new BigDecimal("1900"), BigDecimal.ZERO,
                null, null)).getId();
    }

    @AfterEach
    void tearDown() {
        registers.shutdownNow();
    }

    @Test
    void twoRegistersScanningTheSameProductBothSucceed() throws Exception {
        MockHttpSession firstRegister = new MockHttpSession();
        MockHttpSession secondRegister = new MockHttpSession();

        for (int round = 0; round < ROUNDS; round++) {
            CyclicBarrier start = new CyclicBarrier(2);
            List<Future<Object>> errors = List.of(registers.submit(scanning(firstRegister, start)),
                    registers.submit(scanning(secondRegister, start)));
            for (Future<Object> error : errors) {
                assertNull(error.get());
            }
        }

        assertEquals(5, batches.findById(batchId).orElseThrow().getQuantityRemaining());
    }

    /** Escanea una unidad y devuelve el mensaje de error que vería el cajero, o null si no hubo. */
    private Callable<Object> scanning(MockHttpSession session, CyclicBarrier start) {
        return () -> {
            start.await();
            return mockMvc.perform(post("/pos/scan").session(session).with(TestUsers.as(cashier)).with(csrf())
                            .param("barcode", BARCODE).param("quantity", "1"))
                    .andReturn().getFlashMap().get("error");
        };
    }
}
