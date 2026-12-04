# Parte B: venta con FIFO (POS)

Venta por código de barras con descuento de inventario FIFO (FR-02, US-03). Cubre las tareas B2, B3, B4 y B6 del Sprint 1, y B15, B16 y B17 (US-03) del Sprint 2. Los descuentos por vencimiento están en [`parte-b-vencimientos.md`](parte-b-vencimientos.md).

## Cómo funciona

1. El cajero abre `/pos`, escanea (o escribe) un código y presiona Enter.
2. `SalesServiceImpl.scan` busca el producto y le pide a `FifoAllocator` de qué lotes salen las unidades: primero el que vence antes; a igual fecha, el recibido antes; los que no vencen, al final. Los vencidos no se venden.
3. Cada lote se descuenta en ese momento (US-03: "stock updated instantly"). Queda una línea de venta por lote, con el precio y el descuento de ese lote.
4. La pantalla muestra en cada línea el precio de lista, el descuento y el precio cobrado (B15). Las líneas con descuento se resaltan, para que el cajero pueda explicarle el precio al cliente.
5. **Terminar venta** la cierra. **Cancelar venta** devuelve las unidades a sus lotes y borra la venta.

Los errores de negocio (código inexistente, stock insuficiente, cantidad no válida) se muestran como mensaje y no cortan la venta.

## Dos cajeros a la vez (B16)

`@Version` en `Batch` impide que dos ventas pisen el mismo lote: la segunda transacción falla. En la Entrega 2, el cajero veía entonces una página de error. Ahora `@RetryOnConflict` repite la operación sola:

```mermaid
sequenceDiagram
    participant C1 as Caja 1
    participant C2 as Caja 2
    participant S as SalesServiceImpl (con @RetryOnConflict)
    participant DB as H2 (lote 8, versión 5)
    C1->>S: scan()
    C2->>S: scan()
    S->>DB: caja 1 lee el lote: 10 unidades, versión 5
    S->>DB: caja 2 lee el lote: 10 unidades, versión 5
    S->>DB: caja 1 guarda 9 unidades, versión 6
    S--xDB: caja 2 guarda con versión 5: choque, se deshace toda su transacción
    Note over S: espera unos 20 ms y repite en una transacción nueva
    S->>DB: caja 2 lee otra vez: 9 unidades, versión 6
    S->>DB: caja 2 guarda 8 unidades, versión 7
    S-->>C1: venta registrada
    S-->>C2: venta registrada
```

- Se reintenta hasta 4 veces, y solo ante choques de concurrencia (`ConcurrencyFailureException`). Un error de negocio no se repite.
- Cada intento es una transacción nueva y vuelve a correr FIFO. Si el otro cajero se llevó la última unidad, el segundo recibe el mensaje normal de stock insuficiente.
- Si ni así se puede, `PosController` muestra "Otro cajero está vendiendo el mismo producto en este momento" y la venta en curso sigue abierta.
- `@RetryOnConflict` usa `@Retryable` de Spring 7, así que no agrega dependencias. Lo activa `ResilienceConfig`.

## Archivos por capa (rutas desde `src/main/java/com/inventiq/`)

| Capa | Archivos | Qué hacen |
|---|---|---|
| Dominio | `domain/rules/FifoAllocator`, `BatchAllocation` | La regla FIFO, en Java puro |
| Dominio | `domain/model/exception/InvalidSaleException` | Errores de la venta |
| Aplicación | `application/pos/SalesServiceImpl` | Iniciar, escanear, terminar y cancelar (`@Service`, `@Transactional`) |
| Aplicación | `application/concurrency/RetryOnConflict` | Repite un caso de uso ante un choque de concurrencia |
| Configuración | `infrastructure/config/ClockConfig`, `ResilienceConfig` | `Clock` de la aplicación (America/Bogota) y reintentos |
| Persistencia | `infrastructure/persistence/entity/SaleEntity`, `SaleItemEntity`, `jpa/SaleJpaRepository`, `adapter/SaleRepositoryAdapter` | Ventas y sus ítems con JPA |
| Persistencia | `ProductEntity`, `BatchEntity`, `ProductJpaRepository`, `BatchJpaRepository`, `ProductRepositoryAdapter`, `BatchRepositoryAdapter` | Productos y lotes |
| Presentación | `web/pos/PosController`, `ScanForm`, `SaleScreen`, `SaleLineView` y `templates/pos/sale.html` | Pantalla de ventas (`@Controller` y DTOs) |

## Cambios en archivos de otras letras

- **A2.** Se agregaron tres métodos para poder cancelar una venta: `Batch.restore(int)`, `SaleRepository.delete(Long)` y `SalesService.cancelSale(Long)`. No se cambió nada de lo que ya existía.
- **A5.** La persistencia de Product y Batch se hizo en la Parte B, porque `SalesServiceImpl` necesita esos repositorios para arrancar.
- **C.** `SaleRepository.unitsSoldSince` cuenta solo ventas cerradas.

## Pruebas

`mvnw.cmd test` en Windows o `./mvnw test`.

| Clase | Qué prueba |
|---|---|
| `FifoAllocatorTest` | US-03 esc. 1, una línea por lote, lote vencido y stock insuficiente, sin Spring |
| `SalesServiceImplTest` | US-03 esc. 1 y 2, terminar y cancelar, con los repositorios falsos de `fakes/` |
| `SaleScreenTest` | La línea que ve el cajero: precio de lista, descuento y precio cobrado, sin Spring |
| `SalesPersistenceTest` | Los adaptadores contra H2 con el esquema de Flyway (`@DataJpaTest`) |
| `RetryOnConflictTest` | Reintenta solo los choques, hasta 4 veces, y no los errores de negocio |
| `SaleConcurrencyTest` | Dos hilos sobre el mismo lote: ni stock negativo, ni error, ni unidades perdidas; la última unidad se vende una sola vez; vender mientras el otro cancela |
| `PosConcurrencyTest` | El mismo choque entrando por `/pos/scan`, como dos cajas reales |
| `PosConflictMessageTest` | El mensaje cuando los reintentos no alcanzan |
| `PosControllerCashierTest` | La venta queda a nombre del cajero con sesión |
| `PosDiscountScreenTest` | Venta de un lote con 20 % de descuento, en pantalla |
| `Us03BarcodeSaleAcceptanceTest` | US-03 de punta a punta, con las fechas del Entregable 1 |

Al quitar `@EnableResilientMethods`, `RetryOnConflictTest`, `SaleConcurrencyTest` y `PosConcurrencyTest` fallan: así se comprobó que prueban el reintento de verdad.

## Probarlo a mano

Lo más fácil es el perfil `demo`, que trae 96 productos con sus lotes:

```bash
./mvnw spring-boot:run -Dspring-boot.run.profiles=demo
```

Entra como `cajero` / `cajero123`, escanea `1001` (leche entera Alpina) con cantidad 5 y verás dos líneas: 4 unidades del lote que vence primero y 1 del siguiente.

En una base vacía, los productos se crean en `/products` y los lotes entran al recibir un pedido en `/receiving`.

## Limitaciones conocidas

- El reintento protege los lotes. La venta no tiene `@Version`: si se abre la misma venta en dos pestañas y se escanea en las dos exactamente a la vez, una línea se puede perder. En la operación normal cada cajero tiene su propia venta.
- La vista de inventario (B5) la cubre `/stock`, que hizo la Parte D.

**Uso de IA:** esta parte se desarrolló con ayuda de Claude Code. El autor revisó cada cambio antes de subirlo.
