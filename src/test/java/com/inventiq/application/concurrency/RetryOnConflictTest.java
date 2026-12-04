package com.inventiq.application.concurrency;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

import com.inventiq.domain.model.exception.InsufficientStockException;
import com.inventiq.infrastructure.config.ResilienceConfig;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.context.annotation.AnnotationConfigApplicationContext;
import org.springframework.dao.ConcurrencyFailureException;
import org.springframework.dao.OptimisticLockingFailureException;

/** @RetryOnConflict repite solo los choques de concurrencia. Contexto mínimo: sin base ni servidor. */
class RetryOnConflictTest {

    private final AnnotationConfigApplicationContext context =
            new AnnotationConfigApplicationContext(ResilienceConfig.class, Operation.class);
    private final Operation operation = context.getBean(Operation.class);

    @AfterEach
    void close() {
        context.close();
    }

    @Test
    void aConflictIsRetriedUntilItWorks() {
        assertEquals("listo", operation.failWithConflict(2));
        assertEquals(3, operation.calls());   // 2 choques y el intento que funcionó
    }

    @Test
    void afterFourRetriesTheConflictReachesTheCaller() {
        assertThrows(ConcurrencyFailureException.class, () -> operation.failWithConflict(100));
        assertEquals(5, operation.calls());   // el intento original y 4 reintentos
    }

    @Test
    void aBusinessErrorIsNotRetried() {
        assertThrows(InsufficientStockException.class, () -> operation.failWithBusinessError());
        assertEquals(1, operation.calls());
    }

    /** Caso de uso de mentira: falla las primeras veces y cuenta cuántas veces se ejecutó. */
    static class Operation {

        private int calls;

        @RetryOnConflict
        public String failWithConflict(int times) {
            calls++;
            if (calls <= times) {
                throw new OptimisticLockingFailureException("otro cajero modificó el lote");
            }
            return "listo";
        }

        @RetryOnConflict
        public void failWithBusinessError() {
            calls++;
            throw new InsufficientStockException(1L, 5, 2);
        }

        public int calls() {
            return calls;
        }
    }
}
