package com.inventiq.application.concurrency;

import java.lang.annotation.Documented;
import java.lang.annotation.ElementType;
import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.lang.annotation.Target;
import org.springframework.dao.ConcurrencyFailureException;
import org.springframework.resilience.annotation.Retryable;

/**
 * Repite el caso de uso si otra transacción modificó los mismos datos a la vez (B16, riesgo 2 del
 * Entregable 1).
 *
 * El @Version de Batch hace que la segunda transacción falle en vez de pisar el stock. Con esta
 * anotación el método se vuelve a ejecutar completo, en una transacción NUEVA: lee otra vez los
 * lotes (ya actualizados) y vuelve a decidir con FIFO. Si después de 4 reintentos sigue chocando,
 * la excepción llega al controlador, que muestra un mensaje claro.
 *
 * Solo se reintentan los choques de concurrencia. Un error de negocio (código inexistente, stock
 * insuficiente) no se repite, porque el resultado sería el mismo.
 */
@Documented
@Target(ElementType.METHOD)
@Retention(RetentionPolicy.RUNTIME)
@Retryable(includes = ConcurrencyFailureException.class, maxRetries = 4, delay = 20, jitter = 10)
public @interface RetryOnConflict {
}
