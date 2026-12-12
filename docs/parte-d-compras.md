# Parte D: compras y administración

Pantallas del administrador para cerrar el ciclo de compra: revisar alertas, decidir los borradores, enviar el pedido al proveedor, recibir la mercancía, ajustar el inventario y consultar la auditoría. Cubre FR-08, FR-09, FR-10, FR-11, NFR-02, HU-02 esc. 2 y HU-05 (tareas D1 a D15 del reparto).

## Pantallas y rutas

Todas son solo del administrador. Si el cajero escribe cualquiera de estas rutas, recibe la página 403 (lo comprueba `AccessRulesTest`).

| Pantalla | Rutas | Qué hace |
|---|---|---|
| Inicio del administrador | `GET /admin`, `POST /admin/alerts/{id}/resolve` | Alertas como tarjetas con un botón que lleva a resolverlas, y la tabla "Borradores por aprobar" con **Aprobar** o **Decidir** |
| Pedidos | `GET /orders`, `GET /orders/{id}` | Lista de pedidos y detalle con líneas, total y sugerencias de mínimo de compra |
| Acciones del pedido | `POST /orders/{id}/lines`, `/approve`, `/send`, `/continue`, `/defer`, `/cancel` | Editar líneas, aprobar, enviar por WhatsApp, continuar o aplazar por presupuesto, cancelar |
| Recepción | `GET /receiving`, `GET/POST /receiving/{id}`, `POST /receiving/{id}/close` | Registrar lo que llegó (crea lotes) y cerrar un pedido incompleto |
| Inventario | `GET /stock`, `GET /stock/{productId}`, `POST /stock/{productId}/batches/{batchId}` | Ver lotes y ajustar su cantidad con un motivo |
| Productos | `/products`, `/products/new`, `/products/{id}/edit`, `POST /products/{id}`, `/products/{id}/active` | Crear, editar, activar y desactivar productos |
| Proveedores | `/suppliers`, `/suppliers/new`, `/suppliers/{id}/edit`, `POST /suppliers/{id}`, `/suppliers/{id}/active` | Lo mismo para proveedores (tiempo de entrega, mínimo de compra, WhatsApp) |
| Parámetros | `GET/POST /settings` | Presupuesto semanal, ventanas de cálculo y WhatsApp del administrador |
| Auditoría | `GET /audit?action=&entity=` | Últimas 500 decisiones, filtrables por acción y por tipo de entidad, con enlace a la entidad |

## Arquitectura de la parte D

Los controladores solo leen el formulario, llaman a un servicio y eligen la vista. Las reglas están en el dominio (`PurchaseOrder`, `Settings`, `Supplier`, `Product`) y los servicios coordinan los puertos.

| Capa | Clases (desde `src/main/java/com/inventiq/`) |
|---|---|
| Presentación | `web/admin/AdminHomeController`, `AuditController`, `SettingsController`, `StockController`, `AlertActions`; `web/purchasing/OrdersController`, `ReceivingController`; `web/catalog/ProductController`, `SupplierController`; `web/layout/EntityLinks`, `LayoutModelAdvice`, `Formats` (pesos y estados en español) |
| Aplicación | `application/purchasing/PurchasingServiceImpl` (pedidos, recepción, inventario, parámetros), `PendingDraft`, `SupplierMessage`, `ReceiptLine`, `OrderLineEdit`; `application/catalog/CatalogServiceImpl`; `application/admin/AlertInboxServiceImpl`, `AuditQueryServiceImpl`, `AuditEntry`, `AdminDashboardServiceImpl` (indicadores del inicio y contadores del menú) |
| Dominio | `domain/model/PurchaseOrder`, `PurchaseOrderLine`, `OrderStatus`, `Settings`, `Supplier`, `Product`, `Alert`, `AuditLog`, `AuditAction` |
| Puertos | `PurchaseOrderRepository`, `BatchRepository`, `ProductRepository`, `SupplierRepository`, `SettingsRepository`, `UserRepository`, `AlertRepository`, `AlertService`, `AuditLogRepository`, `AuditRecorder`, `MessageNotifier` |

Cada servicio recibe sus puertos y un `Clock` por constructor, lleva `@Service` y `@Transactional`, y se prueba con los repositorios falsos de `src/test/java/com/inventiq/fakes/`. Toda decisión del administrador queda en `audit_logs` a través de `AuditRecorder`.

## Estados de un pedido

```mermaid
stateDiagram-v2
    [*] --> DRAFT: el motor o el administrador crea el borrador
    DRAFT --> DRAFT: editar líneas / aplazar por presupuesto
    DRAFT --> APPROVED: Aprobar o Continuar con el borrador
    APPROVED --> SENT: Enviar (mensaje por WhatsApp)
    SENT --> PARTIALLY_RECEIVED: recepción incompleta
    SENT --> RECEIVED: recepción completa
    PARTIALLY_RECEIVED --> PARTIALLY_RECEIVED: otra recepción incompleta
    PARTIALLY_RECEIVED --> RECEIVED: llega lo pendiente
    PARTIALLY_RECEIVED --> CLOSED: cerrar con pendientes
    DRAFT --> CANCELLED: Cancelar
    APPROVED --> CANCELLED: Cancelar
    SENT --> CANCELLED: Cancelar
    RECEIVED --> [*]
    CLOSED --> [*]
    CANCELLED --> [*]
```

- **Aplazar** deja el borrador en `DRAFT` con `deferred_by_budget = true` y lo audita como `ORDER_DEFERRED_BY_BUDGET`.
- **Continuar con el borrador** (`PurchaseOrder.continueDespiteBudget`) lo aprueba y quita el aplazamiento, así el análisis diario no lo vuelve a aplazar. Se audita como `ORDER_APPROVED`.
- **Cancelar** se audita como `ORDER_CANCELLED` y marca como resueltas las alertas abiertas del pedido.

## Capturas

Tomadas con el perfil `demo`.

| | |
|---|---|
| ![Inicio del administrador](img/parte-d/inicio.png) Inicio: alertas y borradores por aprobar | ![Inicio en 360 px](img/parte-d/inicio-movil.png) El mismo inicio a 360 px |
| ![Pedidos](img/parte-d/pedidos.png) Lista de pedidos | ![Detalle de un pedido](img/parte-d/pedido-detalle.png) Borrador con sugerencias de mínimo de compra |
| ![Decidir un pedido](img/parte-d/pedido-decidir.png) Borrador fuera del presupuesto: continuar o aplazar | ![Recepción](img/parte-d/recepcion.png) Pedidos por recibir |
| ![Recibir un pedido](img/parte-d/recepcion-pedido.png) Registrar lo que llegó | ![Inventario](img/parte-d/stock.png) Inventario por producto |
| ![Lotes de un producto](img/parte-d/stock-producto.png) Lotes y ajuste con motivo | ![Productos](img/parte-d/productos.png) Productos |
| ![Proveedores](img/parte-d/proveedores.png) Proveedores | ![Parámetros](img/parte-d/parametros.png) Parámetros |
| ![Auditoría](img/parte-d/auditoria.png) Auditoría con filtros | |

## NFR-02: aprobar un pedido en pocos clics

Meta propuesta: aprobar un borrador sugerido en **3 clics o menos** desde que el administrador inicia sesión.

| Camino | Clics |
|---|---|
| Antes de D13: menú Pedidos, abrir el pedido, Aprobar | 3 |
| Desde D13: Inicio → **Aprobar** en "Borradores por aprobar" | **1** |
| Borrador que necesita decisión: Inicio → **Decidir** → Continuar | 2 |

Lo comprueba `Nfr02ApprovalClicksTest`: entra como administrador, busca el botón en `/admin`, envía el formulario y verifica que el pedido quedó `APPROVED` y que se vuelve al inicio.

## Pruebas de la parte D

`.\mvnw.cmd verify` en Windows o `./mvnw verify`. Las pruebas "sin Spring" usan JUnit 5 con los falsos de `fakes/` o Mockito, sin base de datos.

| Clase | Pruebas | Spring | Qué prueba |
|---|---|---|---|
| `PurchaseOrderTest` | 34 | No | Transiciones, guardas de estado, aplazar, continuar, cancelar, cerrar |
| `SettingsTest`, `SupplierTest`, `ProductTest`, `AlertTest`, `AuditLogTest` | 6, 12, 14, 9, 5 | No | Validaciones del dominio |
| `PurchasingServiceImplTest` | 23 | No | Parámetros, ajuste de stock, líneas, aprobar, mensaje, enviar, recibir, cerrar |
| `OrderBudgetDecisionTest` | 8 | No | HU-02 esc. 2: continuar y aplazar, con auditoría y alertas |
| `OrderCancellationTest` | 7 | No | Cancelar en cada estado permitido y rechazar los demás |
| `PendingDraftsTest` | 3 | No | Borradores del inicio y cuáles necesitan decisión |
| `CatalogServiceImplTest` | 14 | No | Productos y proveedores; resolver la alerta de producto sin proveedor |
| `AlertInboxServiceImplTest`, `AuditQueryServiceImplTest` | 3, 11 | No | Bandeja de alertas; filtros y etiquetas de la auditoría |
| `AdminDashboardServiceImplTest`, `FormatsTest` | 4, 2 | No | Indicadores del inicio (presupuesto comprometido, borradores, alertas, ventas de hoy) y formatos |
| `AdminHomeControllerTest`, `AlertActionsTest`, `EntityLinksTest` | 4, 8, 3 | No (Mockito) | Controlador del inicio y enlaces de alertas y auditoría |
| `AdminHomeScreenTest`, `AuditScreenTest`, `OrdersScreenTest`, `OrderBudgetScreenTest`, `OrderCancelScreenTest`, `MoqSuggestionsInOrderTest`, `ReceivingScreenTest`, `StockScreenTest`, `ProductScreenTest`, `SupplierScreenTest`, `SettingsScreenTest`, `LayoutTest` | 2 a 4 cada una | Sí (MockMvc) | Cada pantalla de punta a punta con H2 |
| `Nfr02ApprovalClicksTest` | 4 | Sí | La medición de NFR-02 |
| `AccessRulesTest` | 28 | Sí | NFR-03: el cajero recibe 403 en todas las rutas del administrador |

Cobertura de líneas con JaCoCo (todas las pruebas): `application.admin` 100 %, `application.purchasing` 98 %, `application.catalog` 97,5 %, `domain.model` 100 %, `web.admin` 97,9 %.

## Trazabilidad (RTM) de la parte D

| Requisito | Clases | Tablas | Plantillas | Pruebas |
|---|---|---|---|---|
| FR-08 Ajuste manual de parámetros | `Settings`, `PurchasingServiceImpl.updateSettings`, `adjustStock`, `SettingsController`, `StockController` | `settings`, `batches`, `audit_logs` | `settings/form.html`, `stock/list.html`, `stock/product.html` | `SettingsTest`, `PurchasingServiceImplTest`, `SettingsScreenTest`, `StockScreenTest` |
| FR-09 Mensaje propuesto al proveedor | `PurchasingServiceImpl.buildSupplierMessage`, `sendOrder`, `SupplierMessage`, `MessageNotifier`, `OrdersController` | `purchase_orders`, `purchase_order_lines`, `suppliers`, `audit_logs` | `orders/detail.html` | `PurchasingServiceImplTest`, `OrdersScreenTest` |
| FR-10 Confirmación de recepción | `PurchaseOrder.registerReception`, `closeWithPending`, `PurchasingServiceImpl.confirmReceipt`, `closeOrder`, `ReceiptLine`, `ReceivingController` | `purchase_orders`, `purchase_order_lines`, `batches`, `audit_logs` | `receiving/list.html`, `receiving/order.html` | `PurchaseOrderTest`, `PurchasingServiceImplTest`, `ReceivingScreenTest` |
| FR-11 Historial de auditoría | `AuditQueryServiceImpl`, `AuditEntry`, `AuditController`, `EntityLinks`, `DatabaseAuditRecorder` | `audit_logs`, `users` | `audit/list.html` | `AuditQueryServiceImplTest`, `EntityLinksTest`, `AuditScreenTest`, `DatabaseAuditAndAlertTest` |
| HU-02 esc. 2 Continuar o aplazar | `PurchaseOrder.continueDespiteBudget`, `deferByBudget`, `PurchasingServiceImpl.needsBudgetDecision`, `continueDespiteBudget`, `deferToNextPeriod` | `purchase_orders`, `alerts`, `audit_logs` | `orders/detail.html`, `admin/home.html` | `PurchaseOrderTest`, `OrderBudgetDecisionTest`, `OrderBudgetScreenTest` |
| HU-05 Recepción del pedido (incluye cerrar incompleto) | Las de FR-10 | Las de FR-10 | Las de FR-10 | Las de FR-10 |
| Cancelar pedido | `PurchaseOrder.cancel`, `PurchasingServiceImpl.cancelOrder`, `AuditAction.ORDER_CANCELLED` | `purchase_orders`, `alerts`, `audit_logs` | `orders/detail.html` | `OrderCancellationTest`, `OrderCancelScreenTest` |
| Alertas accionables | `AlertInboxServiceImpl`, `AlertActions`, `CatalogServiceImpl` | `alerts` | `admin/home.html` | `AlertInboxServiceImplTest`, `AlertActionsTest`, `AdminHomeScreenTest`, `CatalogServiceImplTest` |
| NFR-02 Usabilidad (clics para aprobar) | `PendingDraft`, `PurchasingServiceImpl.pendingDrafts`, `AdminHomeController` | `purchase_orders` | `admin/home.html` | `PendingDraftsTest`, `AdminHomeControllerTest`, `Nfr02ApprovalClicksTest` |
| NFR-03 Seguridad (rutas del administrador) | `infrastructure/security/SecurityConfig` | `users` | `error/403.html` | `AccessRulesTest` |

## Limitaciones conocidas

- La auditoría filtra en memoria las últimas 500 decisiones; no tiene paginación ni búsqueda por fecha.
- Abrir el detalle de un borrador con sugerencias de mínimo de compra registra `MOQ_SUGGESTION_MADE` cada vez que se ve (comportamiento del motor de la parte C).
- Un pedido cancelado no se puede reabrir; hay que crear otro borrador.
- El mensaje al proveedor sale por WhatsApp solo con `inventiq.notifier=twilio` y sus credenciales; si no, se escribe en el log (`LoggingMessageNotifier`).
