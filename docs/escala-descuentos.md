# Escala de descuentos por vencimiento (B11)

Resuelve la decisión pendiente 5 de los acuerdos: cuánto se descuenta un lote perecedero según lo que le queda de vida y lo que no se alcanza a vender (FR-07, US-04).

> **Estado:** propuesta por B el 3 de diciembre de 2026. Queda aprobada cuando A, C y D aprueben el pull request de B12, que la lleva al código.

## La escala

| Días que quedan | Riesgo bajo: hasta 1/3 del lote | Riesgo medio: hasta 2/3 | Riesgo alto: más de 2/3 |
| --- | --- | --- | --- |
| 0 a 3 | 15 % | 20 % | 22 % |
| 4 a 7 | 10 % | 15 % | 20 % |
| 8 a 15 | 5 % | 10 % | 15 % |
| 16 o más | 5 % | 5 % | 10 % |

- **Riesgo** = unidades en riesgo ÷ unidades que le quedan al lote.
- **Sin unidades en riesgo**: 0 %.
- **Sin historial de ventas**: el sistema no decide. Crea una alerta y el administrador elige (US-04, escenario 2).
- La tabla está en una sola clase, `ExpiryDiscountScale`. Cambiar la escala es cambiar solo esa tabla y su prueba.

## Las cuatro decisiones

| # | Pregunta | Decisión | Por qué |
| --- | --- | --- | --- |
| 1 | ¿Qué porcentajes? | Escala conservadora, de 5 % a 22 % | Cuida el margen. En la demo el costo es cerca del 78 % del precio, así que 22 % es casi todo el margen |
| 2 | ¿Qué pasa con una decisión manual? | La revisión diaria la respeta | Si no, pisaría el descuento del administrador y repetiría cada día la alerta que ya respondió. Agrega `manualDiscount` a `Batch` y la migración `V3` |
| 3 | ¿Y si el producto tiene varios lotes? | Se descuentan las ventas que se llevan los lotes anteriores | La venta es FIFO. Cada lote por separado contaría las mismas ventas dos veces y el riesgo saldría menor |
| 4 | ¿Y si después baja el riesgo? | Se recalcula cada día: puede subir, bajar o volver a 0 % | El descuento siempre refleja el riesgo de hoy y es fácil de explicar |

**Límite por costo.** La escala conservadora busca no vender por debajo del costo, pero no todos los productos tienen el mismo margen. Por eso el descuento automático nunca pasa de `piso((precio − costo del lote) ÷ precio × 100)`. Un descuento mayor solo lo puede poner el administrador a mano, y la pantalla le avisa que vende por debajo del costo.

## Cómo se calculan las unidades en riesgo

Con un solo lote (acuerdos §5.5):

```
unidades en riesgo = max(0, restantes − techo(unidades por día × días que quedan))
```

Con varios lotes, en orden FIFO:

```
ventas esperadas hasta que vence el lote = techo(unidades por día × días que quedan)
ventas para este lote                    = max(0, ventas esperadas − lo que vendieron los lotes anteriores)
unidades en riesgo                       = restantes − min(restantes, ventas para este lote)
```

Las unidades por día son las de `SalesVelocityCalculator`, la misma regla que usa el motor de reabastecimiento.

## Ejemplos

| Caso | Cálculo | Descuento |
| --- | --- | --- |
| **US-04, escenario 1**: 15 unidades, 10 días, 1 por día | techo(1 × 10) = 10 ventas; 15 − 10 = **5 en riesgo** (1/3, riesgo bajo) | **5 %** |
| Lote con 6 unidades que vence en 8 días y otro con 10 que vence en 10; 1 por día | El primero vende sus 6. Al segundo le quedan 10 − 6 = 4 ventas: **6 en riesgo** (60 %, riesgo medio) | 0 % y **10 %** |
| 8 unidades, 10 días, 1 por día | Alcanzan a venderse: **0 en riesgo** | **0 %** |
| Vence hoy, 5 unidades, precio 4.000 y costo 3.600 | Todo en riesgo: la escala da 22 %, pero el margen es 10 % | **10 %** (limitado por costo) |
| **US-04, escenario 2**: sin ventas en los últimos 30 días | No hay velocidad de venta | Sin descuento + alerta |
