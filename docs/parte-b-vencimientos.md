# Parte B: vencimientos y descuentos (MOD-04)

Descuentos dinámicos por vencimiento (FR-07, US-04). Cubre las tareas B11 a B14 y B17 del Sprint 2, y la mitad de A14 que este módulo necesita. La escala y sus ejemplos están en [`escala-descuentos.md`](escala-descuentos.md).

## Cómo funciona

1. Todos los días a las 06:00 (hora de Bogotá), `ExpiryReviewJob` llama a `DiscountService.runDailyExpiryReview(hoy)`. El administrador también puede lanzarla con **Revisar ahora** en `/discounts`.
2. El servicio busca los lotes que vencen dentro del horizonte de `/settings` (30 días por defecto). Omite los vencidos, los de productos inactivos o no perecederos y los que decidió el administrador.
3. Para cada lote le pide la decisión a `ExpiryDiscountCalculator`:
   - **Con historial de ventas**: calcula las unidades en riesgo, busca el porcentaje en la escala y lo limita al costo. Si cambió, guarda el descuento en el lote y lo registra en la auditoría (`DISCOUNT_APPLIED`).
   - **Sin historial**: no toca el lote y crea la alerta `EXPIRING_WITHOUT_SALES_HISTORY`.
4. El administrador entra al lote y pone un porcentaje o elige **Seguir sin descuento**. La alerta se cierra y la revisión ya no cambia ese lote, hasta que elija **Volver a automático**.
5. La caja cobra el precio con descuento y le muestra al cajero el precio de lista, el porcentaje y el precio cobrado.

## Revisión diaria

```mermaid
sequenceDiagram
    participant J as ExpiryReviewJob (06:00)
    participant S as DiscountServiceImpl
    participant R as Repositorios
    participant C as ExpiryDiscountCalculator
    participant A as AlertService / AuditRecorder
    J->>S: runDailyExpiryReview(hoy)
    S->>R: SettingsRepository.get() y BatchRepository.findExpiringBefore(límite)
    loop por cada lote vigente, perecedero y sin decisión manual
        S->>R: lotes del producto y unidades vendidas en la ventana
        S->>C: discountFor(lote, lotes, velocidad, precio, hoy)
        alt sin historial de ventas
            C-->>S: vacío
            S->>A: raise(EXPIRING_WITHOUT_SALES_HISTORY)
        else con historial
            C-->>S: ExpiryDiscount (riesgo y porcentaje)
            opt el porcentaje cambió
                S->>R: Batch.applyDiscount() y BatchRepository.save()
                S->>A: record(DISCOUNT_APPLIED, motivo)
            end
        end
    end
    S-->>J: lotes que cambiaron
```

Toda la revisión es una sola transacción: o quedan guardados todos los cambios con su auditoría, o ninguno. Si una venta toca un lote al mismo tiempo, `@RetryOnConflict` repite la revisión completa.

## Estados del descuento de un lote

```mermaid
stateDiagram-v2
    [*] --> Automatico : el lote se recibe con 0 %
    Automatico --> Automatico : applyDiscount() en la revisión
    Automatico --> Manual : setManualDiscount()
    Manual --> Manual : setManualDiscount()
    Manual --> Automatico : resumeAutomaticDiscount()
    note right of Manual
        applyDiscount() lanza IllegalStateException:
        la revisión nunca pisa al administrador
    end note
```

## Archivos por capa (rutas desde `src/main/java/com/inventiq/`)

| Capa | Archivos | Qué hacen |
|---|---|---|
| Dominio | `domain/rules/ExpiryRiskCalculator`, `ExpiryRisk` | Unidades en riesgo de cada lote, en orden FIFO |
| Dominio | `domain/rules/ExpiryDiscountScale` | La escala de B11 |
| Dominio | `domain/rules/ExpiryDiscountCalculator`, `ExpiryDiscount` | La decisión completa: riesgo, escala y límite por costo |
| Dominio | `domain/model/Batch` | `setManualDiscount`, `resumeAutomaticDiscount` y la protección de `applyDiscount` |
| Aplicación | `application/pricing/DiscountServiceImpl` | Revisión diaria y decisión manual |
| Aplicación | `application/pricing/ExpiryOverviewServiceImpl`, `ExpiryStatus` | Consulta para la pantalla; no cambia nada |
| Aplicación | `application/pricing/ProductVelocity` | Velocidad de venta con la ventana de `/settings` |
| Infraestructura | `infrastructure/config/SchedulingConfig`, `infrastructure/scheduling/ExpiryReviewJob` | La tarea de las 06:00 (A14) |
| Infraestructura | `db/migration/V3__descuento_manual.sql`, `BatchEntity` | Columna `manual_discount` |
| Presentación | `web/pricing/DiscountController`, `DiscountForm`, `templates/discounts/` | La pantalla `/discounts` |

## Rutas

| Ruta | Qué hace | Cajero | Administrador |
|---|---|---|---|
| `GET /discounts` | Lotes por vencer, con riesgo, descuento y origen | 403 | Sí |
| `POST /discounts/review` | Corre la revisión diaria | 403 | Sí |
| `GET /discounts/batches/{id}` | Detalle de un lote y formulario | 403 | Sí |
| `POST /discounts/batches/{id}` | Guarda `percent` (0 = seguir sin descuento) | 403 | Sí |
| `POST /discounts/batches/{id}/automatic` | Vuelve al descuento automático | 403 | Sí |

**Para D12:** la alerta queda con `relatedEntityType = "Batch"` (`DiscountServiceImpl.BATCH_ENTITY`) y `relatedEntityId` igual al id del lote. El enlace es `/discounts/batches/{relatedEntityId}`.

## Configuración

| Propiedad | Valor por defecto | Para qué |
|---|---|---|
| `inventiq.scheduling.enabled` | `true` (`false` en el perfil `test`) | Encender o apagar las tareas programadas |
| `inventiq.scheduling.expiry-review-cron` | `0 0 6 * * *` | Hora de la revisión, en `America/Bogota` |

Para verla correr sin esperar a las 06:00, cada 30 segundos:

```bash
java -jar target/inventiq.jar --spring.profiles.active=demo "--inventiq.scheduling.expiry-review-cron=*/30 * * * * *"
```

## Cambios en archivos de otras letras (revisar en el PR)

- **Los 4.** `domain/model/Batch`: campo `manualDiscount`, un constructor más (el anterior sigue igual), `setManualDiscount` y `resumeAutomaticDiscount`. `applyDiscount` ahora rechaza un lote con decisión manual.
- **A.** Mitad de A14: `SchedulingConfig` y `ExpiryReviewJob` (solo vencimientos; el análisis de reabastecimiento sigue pendiente de C13). Migración `V3`, columna en `BatchEntity`, dos propiedades y las rutas en `AccessRulesTest`.
- **D.** Enlace "Vencimientos" en `fragments/layout.html` y columna "Descuento" en `stock/product.html`.

## Pruebas

| Clase | Qué prueba | Spring o base |
|---|---|---|
| `ExpiryRiskCalculatorTest` | US-04 esc. 1 (5 en riesgo), varios lotes, redondeo, vence hoy | No |
| `ExpiryDiscountScaleTest` | Las 12 celdas de la escala y sus bordes | No |
| `ExpiryDiscountCalculatorTest` | Regla completa, sin historial, límite por costo | No |
| `BatchTest` | Decisión manual y protección frente a la automática | No |
| `DailyExpiryReviewTest` | US-04 esc. 1 y 2, horizonte, auditoría, sin duplicar alertas | No (repositorios falsos) |
| `ManualDiscountTest` | Decisión del administrador y sus validaciones | No (repositorios falsos) |
| `ExpiryOverviewServiceImplTest` | Datos de la pantalla | No (repositorios falsos) |
| `ExpiryReviewJobTest` | Fecha de Bogotá, hora 06:00, un fallo no tumba la app | No (Mockito) |
| `SchedulingConfigTest` | Se apaga con la propiedad | Contexto mínimo |
| `BatchDiscountPersistenceTest` | Columna `manual_discount` y `findExpiringBefore` | H2 |
| `DiscountScreenTest` | Pantalla completa, errores y enlaces | MockMvc + H2 |
| `AccessRulesTest` | El cajero recibe 403 en las 5 rutas | MockMvc |
| `Us04DynamicDiscountAcceptanceTest` | US-04 de punta a punta: revisión, decisión y venta | MockMvc + H2 |

Cobertura de `application.pricing`: 100 % de líneas. Cobertura del dominio: 99,4 % de líneas.

## Demostración con el perfil `demo`

1. Entrar como `admin`, ir a **Vencimientos** y pulsar **Revisar ahora**: 13 lotes reciben descuento y 2 lotes de Bocadillo (9002) quedan resaltados porque no tienen historial (esc. 1 y 2).
2. Entrar a uno de los lotes de Bocadillo y guardar 15 %. En **Inicio**, su alerta desaparece.
3. En el otro, **Seguir sin descuento**. Revisar otra vez: la alerta no vuelve.
4. Entrar como `cajero` y vender 3 unidades de `9002`: salen dos líneas, una con 15 % y otra sin descuento, porque salen de lotes distintos.

Los números cambian un poco según el día, porque las fechas de la demo son relativas a hoy.

## Limitaciones conocidas

- Si la aplicación está apagada a las 06:00, la revisión de ese día no corre sola. Se puede lanzar con **Revisar ahora**.
- Resolver la alerta desde **Inicio** sin decidir el descuento no es una respuesta: al día siguiente vuelve a aparecer.
- La velocidad de venta es del producto y no del lote, y no anticipa que el descuento la va a subir.

**Uso de IA:** esta parte se desarrolló con ayuda de Claude Code. El autor revisó cada cambio antes de subirlo.
