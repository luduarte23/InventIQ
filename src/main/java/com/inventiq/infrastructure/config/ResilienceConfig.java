package com.inventiq.infrastructure.config;

import org.springframework.context.annotation.Configuration;
import org.springframework.resilience.annotation.EnableResilientMethods;

/**
 * Activa los reintentos de Spring (B16): sin esto, @RetryOnConflict no tiene ningún efecto.
 * El reintento queda por fuera de @Transactional, así cada intento usa una transacción nueva.
 */
@Configuration
@EnableResilientMethods
public class ResilienceConfig {
}
