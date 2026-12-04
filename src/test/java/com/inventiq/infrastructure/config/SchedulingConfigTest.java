package com.inventiq.infrastructure.config;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;
import org.springframework.scheduling.annotation.ScheduledAnnotationBeanPostProcessor;

/** Las tareas programadas se apagan con una propiedad (A14). */
class SchedulingConfigTest {

    private final ApplicationContextRunner context = new ApplicationContextRunner()
            .withUserConfiguration(SchedulingConfig.class);

    @Test
    void byDefaultTheScheduledTasksAreOn() {
        context.run(app -> assertThat(app).hasSingleBean(ScheduledAnnotationBeanPostProcessor.class));
    }

    @Test
    void theyAreOffWithThePropertyInFalse() {
        context.withPropertyValues("inventiq.scheduling.enabled=false")
                .run(app -> assertThat(app).doesNotHaveBean(ScheduledAnnotationBeanPostProcessor.class));
    }
}
