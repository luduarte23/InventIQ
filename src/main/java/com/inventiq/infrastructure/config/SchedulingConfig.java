package com.inventiq.infrastructure.config;

import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Configuration;
import org.springframework.scheduling.annotation.EnableScheduling;

/**
 * Activa las tareas programadas (A14). Con inventiq.scheduling.enabled=false no corre ninguna; así
 * están apagadas en el perfil "test".
 */
@Configuration
@EnableScheduling
@ConditionalOnProperty(name = "inventiq.scheduling.enabled", havingValue = "true", matchIfMissing = true)
public class SchedulingConfig {
}
