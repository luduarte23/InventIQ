# Arquitectura de InventIQ

> **Estado:** Sprint 2 (Entrega 3), en curso. Este documento describe la arquitectura **tal como está construida** en `main`. La versión entregada en el Incremento 1 es la etiqueta `v0.2`.
> La arquitectura planeada está en la Entrega 1; aquí se muestra cómo se llevó al código y qué falta.
> Las partes todavía en desarrollo están marcadas como _pendiente_.

Contenido:

1. [Visión general](#1-visión-general)
2. [Capas y regla de dependencias](#2-capas-y-regla-de-dependencias)
3. [Módulos: de lo planeado a lo construido](#3-módulos-de-lo-planeado-a-lo-construido)
4. [Modelo de dominio](#4-modelo-de-dominio)
5. [Puertos y adaptadores](#5-puertos-y-adaptadores)
6. [Persistencia](#6-persistencia)
7. [Seguridad](#7-seguridad)
8. [Recorrido de una venta](#8-recorrido-de-una-venta)
9. [Tareas programadas y notificaciones](#9-tareas-programadas-y-notificaciones)
10. [Decisiones de arquitectura](#10-decisiones-de-arquitectura)
11. [Cómo se verifica la arquitectura](#11-cómo-se-verifica-la-arquitectura)
12. [Pendientes](#12-pendientes)

---

## 1. Visión general

InventIQ es un **monolito en capas** hecho con Spring Boot 4.1 y Java 21. Las pantallas son HTML generado en el servidor con Thymeleaf, y los datos se guardan en una base H2 embebida en un archivo. Todo se entrega como un solo archivo ejecutable, `inventiq.jar`, que solo necesita Java 21.

```mermaid
flowchart LR
    Lector["Lector de código de barras<br/>(USB, modo teclado)"] --> Nav
    Nav["Navegador<br/>cajero o administrador"] -- "HTTP" --> App
    subgraph App["inventiq.jar"]
        direction TB
        Tomcat["Servidor web embebido"] --> Sec["Spring Security"]
        Sec --> Capas["Presentación → Aplicación → Dominio<br/>Infraestructura"]
    end
    App -- "JPA + Flyway" --> DB[("data/inventiqdb.mv.db<br/>H2 en archivo")]
    App -- "HTTPS, opcional" --> Twilio["Twilio<br/>WhatsApp de proveedores y administrador"]
```

- **Un proceso, un archivo de base de datos.** No hay que instalar un servidor de base de datos ni un servidor web.
- **La base se crea al lado del JAR**, en la carpeta `data`. Flyway crea las tablas en el primer arranque.
- **El lector de código de barras no necesita controlador**: escribe el código como si fuera un teclado en el campo de la pantalla de ventas.
- **WhatsApp es opcional**: por defecto los mensajes se escriben en el log. Con las variables de entorno de Twilio se envían de verdad (ver [sección 5](#5-puertos-y-adaptadores)).
- **El sistema también trabaja solo**: todos los días a las 06:00 revisa los vencimientos y le envía un resumen al administrador (ver [sección 9](#9-tareas-programadas-y-notificaciones)).

---

## 2. Capas y regla de dependencias

El código está en el paquete `com.inventiq`, dividido en cuatro capas:

| Capa | Paquetes | Contiene | Puede usar |
| --- | --- | --- | --- |
| **Presentación** | `presentation`, `web` | Controladores, formularios y vistas Thymeleaf | Aplicación y modelo del dominio |
| **Aplicación** | `application` | Casos de uso: un servicio por módulo, que coordina el dominio y los repositorios | Dominio |
| **Dominio** | `domain` | Entidades, reglas de negocio y las interfaces (puertos) que necesita. Java puro | Nada fuera de sí mismo |
| **Infraestructura** | `infrastructure` | Tecnología: JPA, seguridad, notificador, configuración | Dominio y aplicación |

```mermaid
flowchart TD
    P["Presentación<br/>presentation, web"] --> A["Aplicación<br/>application"]
    P --> D["Dominio<br/>domain"]
    A --> D
    I["Infraestructura<br/>infrastructure"] --> A
    I --> D
```

Las flechas indican "depende de". Lo importante es lo que **no** aparece:

- **El dominio no depende de nada.** No importa Spring, JPA, Hibernate ni Twilio, y no lee el reloj del sistema. Por eso sus reglas se prueban sin levantar Spring ni una base de datos.
- **Nadie depende de la infraestructura.** El dominio declara interfaces (por ejemplo `ProductRepository` o `MessageNotifier`) y la infraestructura las implementa. Spring conecta cada interfaz con su implementación al arrancar. Cambiar la base de datos o el proveedor de mensajes no obliga a tocar el dominio ni los servicios.
- **Nadie depende de la presentación.** Las pantallas se pueden cambiar sin afectar las reglas.

La infraestructura usa la aplicación en un único punto: `InventiqAuthenticationProvider` llama a `AuthenticationService` para verificar el login (ver [sección 7](#7-seguridad)).

**Sobre `web` y `presentation`:** los acuerdos del equipo nombran la capa `presentation`. Las pantallas de ventas y vencimientos (Parte B), reabastecimiento (Parte C) y administración (Parte D) se hicieron en `web`, y el inicio de sesión en `presentation`. Las dos cuentan como capa de presentación y las reglas de arquitectura las tratan igual. Unificar el nombre está en [pendientes](#12-pendientes).

---

## 3. Módulos: de lo planeado a lo construido

| Módulo | Nombre | Paquetes | Estado |
| --- | --- | --- | --- |
| MOD-01 | Seguridad y acceso | `application.security`, `infrastructure.security`, `presentation.security` | Construido |
| MOD-02 | POS e inventario | `application.pos`, `domain.rules` (FIFO), `web.pos` | Construido |
| MOD-03 | Motor de reabastecimiento | `application.replenishment`, `domain.rules` (velocidad, ROP, MOQ, presupuesto), `web.replenishment` | Construido |
| MOD-04 | Vencimientos y precios | `application.pricing`, `domain.rules` (riesgo y escala de descuentos), `web.pricing`, `infrastructure.scheduling` | Construido (Sprint 2) |
| MOD-05 | Compras y administración | `application.purchasing`, `application.catalog`, `application.admin`, `web.purchasing`, `web.catalog`, `web.admin` | Construido |
| MOD-06 | Infraestructura y despliegue | `infrastructure.persistence`, `infrastructure.messaging`, `infrastructure.scheduling`, `infrastructure.config`, `db/migration` | Construido, con el adaptador de Twilio y las tareas programadas |

Cada módulo atraviesa las capas: por ejemplo, MOD-02 tiene su pantalla en presentación, su servicio en aplicación y la regla FIFO en el dominio.

### Servicios de aplicación

| Servicio (interfaz) | Implementación | Módulo |
| --- | --- | --- |
| `AuthenticationService` | `AuthenticationServiceImpl` | MOD-01 |
| `SalesService` | `SalesServiceImpl` | MOD-02 |
| `ReplenishmentService` | `ReplenishmentServiceImpl` | MOD-03 |
| `DiscountService` | `DiscountServiceImpl` | MOD-04 |
| `ExpiryOverviewService` | `ExpiryOverviewServiceImpl` | MOD-04 |
| `PurchasingService` | `PurchasingServiceImpl` | MOD-05 |
| `CatalogService` | `CatalogServiceImpl` | MOD-05 |
| `AlertInboxService` | `AlertInboxServiceImpl` | MOD-05 |
| — | `AdminSummaryService` (clase, sin interfaz) | Transversal: resumen diario por WhatsApp |

Los controladores solo conocen la interfaz del servicio. Así, cada parte del equipo pudo programar su pantalla contra un contrato acordado antes de que existiera la implementación.

- **`PurchasingService`**: configuración del negocio, ajustes manuales de stock con motivo, edición y aprobación de pedidos, mensaje al proveedor, envío, recepción (que crea los lotes) y cierre de pedidos recibidos en parte. Las acciones del administrador reciben su id para la auditoría.
- **`CatalogService`** y **`AlertInboxService`** no estaban en el contrato inicial; los agregó la Parte D para el catálogo de productos y proveedores, y para la bandeja de alertas del administrador.
- **`DiscountService`** recalcula a diario el descuento de los lotes que vencen pronto y atiende la decisión manual del administrador. **`ExpiryOverviewService`** arma la vista de lotes por vencer para la pantalla. Los dos son de la Parte B, en el Sprint 2.
- **`AdminSummaryService`** arma y envía el resumen diario al administrador (ver [sección 9](#9-tareas-programadas-y-notificaciones)).

### Pantallas

| Pantalla | Rutas | Módulo | Quién entra |
| --- | --- | --- | --- |
| Inicio de sesión | `/login` | MOD-01 | Todos |
| Ventas | `/pos/**` | MOD-02 | Cajero y administrador |
| Inicio del administrador y alertas | `/admin/**` | MOD-05 | Administrador |
| Reabastecimiento | `/replenishment/**` | MOD-03 | Administrador |
| Pedidos | `/orders/**` | MOD-05 | Administrador |
| Recepción de pedidos | `/receiving/**` | MOD-05 | Administrador |
| Inventario por lotes | `/stock/**` | MOD-05 | Administrador |
| Vencimientos y descuentos | `/discounts/**` | MOD-04 | Administrador |
| Productos | `/products/**` | MOD-05 | Administrador |
| Proveedores | `/suppliers/**` | MOD-05 | Administrador |
| Configuración | `/settings` | MOD-05 | Administrador |

Todas las pantallas comparten un menú (`templates/fragments/layout.html`). `LayoutModelAdvice` le pasa a cada vista el usuario con sesión y si es administrador, para mostrar solo los enlaces que le corresponden. El menú solo oculta enlaces: quién puede entrar a cada ruta lo sigue decidiendo `SecurityConfig`.

---

## 4. Modelo de dominio

Las entidades están en `domain.model` y son clases Java normales, sin anotaciones de JPA.

```mermaid
classDiagram
    class User {
        username
        passwordHash
        role
        active
    }
    class Supplier
    class Product {
        barcode
        salePrice
        perishable
        safetyStock
        reorderPoint
        active
        version
    }
    class Batch {
        quantityReceived
        quantityRemaining
        expirationDate
        discountPercent
        manualDiscount
        version
        +consume()
        +restore()
        +isExpired(today)
        +applyDiscount()
    }
    class Sale {
        createdAt
        closedAt
        total
        +open()
        +addItem()
        +close()
    }
    class SaleItem {
        quantity
        unitPrice
        discountPercent
        +subtotal()
    }
    class PurchaseOrder {
        status
        needsReview
        deferredByBudget
        totalCost
        +draft()
        +addLine()
        +updateLine()
        +removeLine()
        +approve()
        +markSent()
        +registerReception()
        +closeWithPending()
        +cancel()
    }
    class PurchaseOrderLine
    class Settings {
        weeklyBudget
        salesWindowDays
        reviewPeriodDays
        expiryReviewHorizonDays
        adminWhatsappNumber
    }
    class AuditLog
    class Alert {
        +raise()
        +resolve()
    }

    Product --> Supplier : proveedor (opcional)
    Batch --> Product : lote de
    Batch --> PurchaseOrder : llegó con (opcional)
    Sale *-- SaleItem : contiene
    SaleItem --> Batch : sale de
    Sale --> User : cajero
    PurchaseOrder *-- PurchaseOrderLine : contiene
    PurchaseOrder --> Supplier : a (opcional)
    PurchaseOrderLine --> Product : pide
```

### Agregados

Dos grupos de objetos se guardan y se modifican siempre juntos, a través de su objeto raíz:

- **`Sale` + `SaleItem`**: los ítems solo se agregan con `Sale.addItem()`, y una venta cerrada no se modifica. `SaleItem` guarda el precio ya con descuento y el porcentaje aplicado, para que el historial no cambie si el precio cambia después.
- **`PurchaseOrder` + `PurchaseOrderLine`**: las líneas solo se agregan, cambian o quitan a través del pedido (`addLine`, `updateLine`, `removeLine`), que valida que su estado lo permita y recalcula el costo total. Un pedido sin proveedor queda marcado "por revisar" (`needsReview`), y uno que no cabe en el presupuesto queda marcado como aplazado (`deferredByBudget`).

Otros detalles del modelo:

- **`Product`** puede no tener proveedor (`supplierId` vacío); el sistema lo señala con una alerta. Guarda su punto de reorden y su stock de seguridad.
- **`Batch`** (lote) guarda cuántas unidades llegaron y cuántas quedan, la fecha de vencimiento (vacía si el producto no es perecedero), el descuento vigente del lote y, si llegó con un pedido, de cuál. Desde el Sprint 2 guarda además si el descuento lo decidió el administrador (`manualDiscount`): en ese caso la revisión diaria no lo cambia.

Los cambios de estado de un pedido los controla la propia entidad:

```mermaid
stateDiagram-v2
    [*] --> DRAFT : borrador
    DRAFT --> APPROVED : approve()
    APPROVED --> SENT : markSent()
    SENT --> PARTIALLY_RECEIVED : recepción parcial
    SENT --> RECEIVED : recepción completa
    PARTIALLY_RECEIVED --> PARTIALLY_RECEIVED : otra recepción parcial
    PARTIALLY_RECEIVED --> RECEIVED : recepción completa
    PARTIALLY_RECEIVED --> CLOSED : closeWithPending()
    DRAFT --> CANCELLED : cancel()
    APPROVED --> CANCELLED : cancel()
    SENT --> CANCELLED : cancel()
    RECEIVED --> [*]
    CLOSED --> [*]
    CANCELLED --> [*]
```

Un pedido que llegó incompleto y al que no le va a llegar el resto se cierra con `closeWithPending()`: queda en `CLOSED`, con las cantidades que sí se recibieron, y deja de aparecer como pendiente de recepción.

### Otras entidades

- **`Settings`**: una sola fila (id 1) con los parámetros del negocio: presupuesto semanal, ventanas de cálculo y número de WhatsApp del administrador. La crea la migración `V2`.
- **`AuditLog`**: registro de decisiones automáticas y manuales (`AuditAction`), por ejemplo el recálculo de un ROP o la aprobación de un pedido.
- **`Alert`**: avisos para el administrador (`AlertType`), por ejemplo stock bajo o un producto sin proveedor.

### Reglas de negocio puras (`domain.rules`)

| Regla | Clase | Qué calcula |
| --- | --- | --- |
| FIFO | `FifoAllocator` → `BatchAllocation` | De qué lotes salen las unidades vendidas: primero los más antiguos |
| Velocidad de ventas | `SalesVelocityCalculator` | Unidades vendidas por día en la ventana configurada |
| Punto de reorden | `ReorderPointCalculator` | El nivel de stock que dispara una sugerencia de compra |
| Pedido mínimo | `MoqCompletion` (`MoqCandidate` → `MoqCompletionResult`, `MoqSuggestion`) | Qué productos agregar para alcanzar el mínimo del proveedor |
| Presupuesto | `BudgetPrioritizer` (`BudgetCandidate` → `BudgetAllocation`) | Qué pedidos caben en el presupuesto semanal y cuáles se aplazan |
| Unidades en riesgo | `ExpiryRiskCalculator` → `ExpiryRisk` | Cuántas unidades de cada lote se van a vencer al ritmo de ventas actual. Reparte las ventas esperadas en orden FIFO, para no contarlas dos veces entre lotes |
| Escala de descuentos | `ExpiryDiscountScale` | El porcentaje según los días que quedan y la parte del lote en riesgo (tabla abajo) |
| Descuento por vencimiento | `ExpiryDiscountCalculator` → `ExpiryDiscount` | Combina las dos anteriores. Sin historial de ventas no devuelve nada: decide el administrador |

La escala la propuso la Parte B y la aprobó el equipo (decisión pendiente 5 de los acuerdos). Cambiarla es cambiar solo la tabla de `ExpiryDiscountScale`:

| Días que quedan | Riesgo hasta 1/3 del lote | Riesgo hasta 2/3 | Riesgo mayor |
| --- | --- | --- | --- |
| 0 a 3 | 15 % | 20 % | 22 % |
| 4 a 7 | 10 % | 15 % | 20 % |
| 8 a 15 | 5 % | 10 % | 15 % |
| 16 o más | 5 % | 5 % | 10 % |

Sin unidades en riesgo no hay descuento. El detalle del módulo está en [`parte-b-vencimientos.md`](parte-b-vencimientos.md).

Estas clases reciben datos y devuelven resultados, sin guardar nada ni consultar la base. Los servicios de aplicación les pasan los datos y guardan los resultados.

### Errores y fechas

- **Errores de negocio**: heredan de `DomainException` (`UnknownBarcodeException`, `InsufficientStockException`, `InvalidSaleException`, `InvalidCredentialsException`). Su mensaje está en español y la pantalla lo muestra tal cual, sin interrumpir lo que el usuario estaba haciendo.
- **Fechas**: el dominio nunca lee la fecha del sistema. Recibe la fecha como parámetro (por ejemplo `Batch.isExpired(today)` o `Sale.open(cashierId, now)`); los servicios la obtienen de un `Clock` que provee `ClockConfig`, con la zona horaria `America/Bogota`. Así las reglas que dependen del tiempo (vencimientos, ventanas de ventas) se prueban con fechas fijas.

---

## 5. Puertos y adaptadores

Un **puerto** es una interfaz que el dominio declara en `domain.port`, y un **adaptador** es la clase que la implementa con una tecnología concreta.

| Puerto | Implementación | Ubicación |
| --- | --- | --- |
| `UserRepository`, `SupplierRepository`, `ProductRepository`, `BatchRepository`, `SaleRepository`, `PurchaseOrderRepository`, `SettingsRepository`, `AuditLogRepository`, `AlertRepository` | `<Nombre>RepositoryAdapter` | `infrastructure.persistence.adapter` |
| `MessageNotifier` | `LoggingMessageNotifier` (con `inventiq.notifier=log`, el valor por defecto) | `infrastructure.messaging` |
| `MessageNotifier` | `TwilioMessageNotifier` (con `inventiq.notifier=twilio`) | `infrastructure.messaging` |
| `AuditRecorder` | `DatabaseAuditRecorder` | `application.purchasing` |
| `AlertService` | `DatabaseAlertService` | `application.purchasing` |

- **`MessageNotifier`** devuelve un `NotificationResult` y nunca lanza excepciones: si un envío falla, el sistema sigue funcionando y quien llamó crea la alerta `NOTIFICATION_FAILED`. `LoggingMessageNotifier`, el predeterminado, escribe el mensaje en el log con la etiqueta `[WhatsApp simulado]` y oculta parte del número.
- **`TwilioMessageNotifier`** llama directamente a la API REST de Twilio con el `RestClient` de Spring, sin la librería de Twilio. Las credenciales se leen de variables de entorno y nunca aparecen en el log ni en los errores; si faltan, la aplicación arranca igual y cada envío falla con un mensaje claro. Tiene un tiempo límite de 10 segundos.
- **Modo de prueba de Twilio:** la cuenta gratuita no permite enviar texto propio, solo las plantillas de Twilio. Con la variable `TWILIO_CONTENT_SID` el adaptador envía esa plantilla y deja el texto real en el log. Con una cuenta paga se quita la variable y se envía el texto, sin cambiar el código.
- **`AuditRecorder` y `AlertService`** se implementan en la capa de aplicación porque no usan ninguna tecnología: solo combinan repositorios del dominio.
- **Para las pruebas** hay versiones en memoria de cada repositorio (`src/test/java/com/inventiq/fakes`, por ejemplo `InMemoryProductRepository`). Los servicios se prueban con ellas, sin base de datos.

---

## 6. Persistencia

### Patrón entidad / repositorio JPA / adaptador

El modelo del dominio y las tablas están separados por tres clases por cada entidad:

```mermaid
flowchart LR
    S["Servicio de aplicación"] --> Port["ProductRepository<br/>(puerto del dominio)"]
    Adapter["ProductRepositoryAdapter"] -. "implementa" .-> Port
    Adapter --> Jpa["ProductJpaRepository<br/>(Spring Data)"]
    Jpa --> Entity["ProductEntity<br/>(anotaciones JPA)"]
    Entity --> Table[("tabla products")]
```

- **`<Nombre>Entity`** (`infrastructure.persistence.entity`): la clase con anotaciones JPA que corresponde a la tabla. Convierte desde y hacia el modelo con `fromDomain` y `toDomain`.
- **`<Nombre>JpaRepository`** (`infrastructure.persistence.jpa`): la interfaz de Spring Data que hace las consultas.
- **`<Nombre>RepositoryAdapter`** (`infrastructure.persistence.adapter`): implementa el puerto del dominio usando las dos anteriores.

Los agregados se guardan completos: al guardar un `PurchaseOrder` se guardan sus líneas, y una línea quitada del pedido se borra de la tabla.

### Esquema y migraciones

- **Flyway** crea y actualiza el esquema con los scripts de `src/main/resources/db/migration`:
  - `V1__esquema_inicial.sql`: las tablas `users`, `suppliers`, `products`, `batches`, `sales`, `sale_items`, `purchase_orders`, `purchase_order_lines`, `settings`, `audit_logs` y `alerts`.
  - `V2__configuracion_inicial.sql`: la fila única de `settings` con valores iniciales.
  - `V3__descuento_manual.sql` (Sprint 2): la columna `batches.manual_discount`, para que la revisión diaria no pise un descuento decidido por el administrador.
- **Una migración fusionada no se edita nunca.** Cualquier cambio de esquema es una migración nueva (`V3`, `V4`, ...).
- **Hibernate solo valida** (`spring.jpa.hibernate.ddl-auto=validate`): comprueba al arrancar que las entidades coinciden con las tablas, pero nunca las modifica. Un desajuste se detecta al arrancar y no en producción.
- **Los enums se guardan como texto** (`VARCHAR`), no como números, para que agregar un valor nuevo no altere los datos existentes.
- **`Product` y `Batch` tienen columna `version`** (bloqueo optimista): si dos ventas modifican el mismo lote al mismo tiempo, la segunda falla en vez de descontar mal el inventario. Desde el Sprint 2 esa segunda operación se repite sola (ver [sección 8](#8-recorrido-de-una-venta)).

### Perfiles

| Perfil | Base de datos | Uso |
| --- | --- | --- |
| _(por defecto)_ | `data/inventiqdb` (archivo) | Desarrollo e instalación en la tienda |
| `demo` | `data/inventiq-demo` (archivo aparte) | Presentaciones: carga además `db/demo/R__datos_demo.sql` con datos de ejemplo |
| `test` | En memoria | Pruebas automáticas; se activa solo al ejecutar las pruebas |

El script demo es "repetible" (`R__`): Flyway lo vuelve a aplicar cada vez que cambia. Nunca se guarda en `db/migration`, para que los datos de ejemplo no lleguen a una instalación real.

---

## 7. Seguridad

### Componentes

| Clase | Capa | Responsabilidad |
| --- | --- | --- |
| `SecurityConfig` | Infraestructura | Reglas de acceso por ruta, login, logout y CSRF |
| `InventiqAuthenticationProvider` | Infraestructura | Conecta el formulario de login de Spring Security con `AuthenticationService` |
| `AuthenticationServiceImpl` | Aplicación | Verifica usuario, contraseña y que el usuario esté activo |
| `PasswordEncoderConfig` | Infraestructura | Define BCrypt como algoritmo de contraseñas |
| `InitialUsers` | Infraestructura | Crea `admin` y `cajero` al arrancar si no existen |
| `LoginController`, `HomeController` | Presentación | Página de login y redirección de `/` según el rol: el cajero a `/pos`, el administrador a `/admin` |
| `AuthenticatedUser` | Aplicación | El usuario guardado en la sesión: id, nombre y rol |

### Reglas de acceso

| Ruta | Sin sesión | Cajero | Administrador |
| --- | --- | --- | --- |
| `/login` | Sí | Sí | Sí |
| `/` | Al login | Redirige a `/pos` | Redirige a `/admin` |
| `/pos/**` | Al login | Sí | Sí |
| Cualquier otra (`/admin`, `/replenishment`, `/orders`, `/receiving`, `/stock`, `/discounts`, `/products`, `/suppliers`, `/settings`, `/h2-console`, pantallas futuras) | Al login | No (403) | Sí |

La última fila es **cerrada por defecto**: una pantalla nueva queda solo para el administrador sin que nadie tenga que acordarse de protegerla. Para abrirla al cajero hay que agregarla explícitamente en `SecurityConfig`.

### Inicio de sesión

```mermaid
sequenceDiagram
    actor U as Usuario
    participant F as Spring Security
    participant P as InventiqAuthenticationProvider
    participant S as AuthenticationServiceImpl
    participant R as UserRepository
    U->>F: POST /login (usuario, contraseña, token CSRF)
    F->>P: authenticate()
    P->>S: login(usuario, contraseña)
    S->>R: findByUsername(usuario)
    R-->>S: User o vacío
    alt credenciales correctas y usuario activo
        S-->>P: AuthenticatedUser
        P-->>F: autenticado con ROLE_ADMIN o ROLE_CASHIER
        F-->>U: guarda la sesión y redirige a /
    else cualquier otro caso
        S-->>P: InvalidCredentialsException
        P-->>F: BadCredentialsException
        F-->>U: redirige a /login?error
    end
```

- **Una sola lógica de login**: Spring Security maneja la sesión, la cookie y el CSRF, pero la verificación la hace siempre `AuthenticationService`, que es parte del contrato del equipo.
- **El usuario de la sesión es un `AuthenticatedUser`**: los controladores obtienen de ahí el id de quien está trabajando. Así, cada venta queda a nombre del cajero que la hizo.
- **No se revela qué usuarios existen**: un usuario inexistente, una contraseña incorrecta y un usuario inactivo reciben el mismo mensaje. Cuando el usuario no existe, igual se ejecuta una comparación BCrypt para que el tiempo de respuesta tampoco lo delate.
- **Contraseñas con hash BCrypt**: en la base nunca está la contraseña en texto.
- **Usuarios iniciales**: `InitialUsers` crea `admin` y `cajero` al arrancar, solo si no existen, y nunca modifica uno existente. Las contraseñas vienen de `application.properties` y en una instalación real se definen con las variables de entorno `INVENTIQ_INITIALUSERS_ADMINPASSWORD` e `INVENTIQ_INITIALUSERS_CASHIERPASSWORD`.
- **CSRF**: todo formulario que envía datos (`POST`) lleva un token que Thymeleaf agrega solo cuando se usa `th:action`. Sin el token, la petición se rechaza. Esto impide que otra página web haga acciones a nombre del usuario.
- **Consola de H2**: solo para el administrador, y se puede desactivar con `--spring.h2.console.enabled=false`.
- **Páginas de error propias** (`templates/error/403.html`, `404.html` y `5xx.html`): en español, con el menú y un enlace al inicio. La de 5xx no muestra detalles técnicos. Spring Boot las usa por convención, sin controladores.

---

## 8. Recorrido de una venta

Este caso muestra cómo una acción del cajero atraviesa todas las capas.

```mermaid
sequenceDiagram
    actor C as Cajero
    participant PC as PosController
    participant SS as SalesServiceImpl
    participant FA as FifoAllocator
    participant Repo as Repositorios
    C->>PC: POST /pos/scan (código, cantidad)
    opt no hay venta en curso en la sesión
        PC->>SS: startSale(id del cajero de la sesión)
        SS->>Repo: guarda la venta abierta
        SS-->>PC: Sale
    end
    PC->>SS: scan(id de la venta, código, cantidad)
    SS->>Repo: ProductRepository.findByBarcode(código)
    SS->>Repo: BatchRepository.findAvailableByProduct(producto, hoy)
    SS->>FA: allocate(producto, lotes, cantidad, hoy)
    FA-->>SS: lista de BatchAllocation (lotes más antiguos primero)
    loop por cada lote asignado
        SS->>SS: Batch.consume() y Sale.addItem() con el precio del lote
        SS->>Repo: BatchRepository.save(lote)
    end
    SS->>Repo: SaleRepository.save(venta)
    SS-->>PC: ScanResult (producto, líneas nuevas, total)
    PC-->>C: redirige a /pos con la venta actualizada
```

- **El controlador no tiene reglas de negocio**: recibe el formulario, llama al servicio y muestra el resultado. Si el servicio lanza una `DomainException` (código desconocido, stock insuficiente), el controlador muestra el mensaje y la venta en curso sigue intacta.
- **El servicio coordina**: valida la cantidad, comprueba que la venta exista y siga abierta, busca los datos con los repositorios, le pide la decisión a la regla pura (`FifoAllocator`) y guarda el resultado. Un código inexistente o de un producto inactivo lanza `UnknownBarcodeException` sin tocar nada.
- **La regla decide**: `FifoAllocator` no sabe de bases de datos ni de pantallas. Si no alcanza el stock, lanza `InsufficientStockException`.
- **Una línea por lote**: si las unidades salen de dos lotes, la venta tiene dos líneas, cada una con el precio y el descuento de su lote.
- **Todo o nada**: cada operación del servicio es una transacción (`@Transactional`). Si algo falla a mitad de un escaneo, no queda ningún lote descontado ni ninguna línea guardada.
- **Ventas simultáneas** (riesgo 2 del Entregable 1): si dos cajeros venden del mismo lote a la vez, el `@Version` hace fallar la segunda transacción. La anotación `@RetryOnConflict` (Sprint 2) la repite completa, en una transacción nueva, hasta 4 veces: vuelve a leer los lotes y a decidir con FIFO. Los errores de negocio (código inexistente, stock insuficiente) no se repiten.
- **El precio cobrado incluye el descuento del lote**, y la pantalla de ventas lo muestra: precio de lista, porcentaje y precio final.
- **Cada acción termina en una redirección** a `/pos`, así recargar la página nunca repite un escaneo.
- **Terminar** (`/pos/finish`) cierra la venta; no se puede terminar una venta sin productos. **Cancelar** (`/pos/cancel`) devuelve las unidades a los mismos lotes de donde salieron y borra la venta.

El detalle de la Parte B está en [`parte-b-ventas.md`](parte-b-ventas.md).

---

## 9. Tareas programadas y notificaciones

El Entregable 1 define a InventIQ como un motor que decide de forma autónoma y avisa al administrador sin que tenga que revisar la aplicación. Esa parte vive en `infrastructure.scheduling` y en `AdminSummaryService`.

```mermaid
sequenceDiagram
    participant J as ExpiryReviewJob<br/>(06:00, Bogotá)
    participant D as DiscountServiceImpl
    participant S as AdminSummaryService
    participant N as MessageNotifier
    J->>D: runDailyExpiryReview(hoy)
    D-->>J: lotes cuyo descuento cambió
    J->>S: sendExpiryReviewSummary(hoy, cambios)
    alt hay cambios o alertas pendientes
        S->>N: send(WhatsApp del administrador, resumen)
        opt el envío falla
            S->>S: alerta NOTIFICATION_FAILED
        end
    end
```

- **Las tareas no tienen lógica propia** (acuerdos §7): llaman al mismo servicio que usa el botón "Revisar ahora" de la pantalla de vencimientos.
- **Se apagan con una propiedad** (`inventiq.scheduling.enabled=false`), y están apagadas en las pruebas. El horario se cambia con `inventiq.scheduling.expiry-review-cron`.
- **Usan la fecha de Bogotá**, no la del servidor, a través del `Clock` de `ClockConfig`.
- **Un fallo no tumba la aplicación**: queda en el log y la tarea vuelve a correr al día siguiente.
- **El resumen al administrador** cuenta los descuentos que cambiaron y las alertas pendientes. Si no hay nada que contar, no envía nada. Si el envío falla, crea una alerta, que no se repite mientras siga abierta.
- **Pendiente:** el análisis de reabastecimiento programado y su parte del resumen (borradores creados y pedidos aplazados) se agregan cuando exista `runReplenishmentAnalysis()` (tarea C13).

---

## 10. Decisiones de arquitectura

| # | Decisión | Por qué | Costo aceptado |
| --- | --- | --- | --- |
| D1 | Monolito en capas con MVC | Un solo despliegue, simple de instalar y de desarrollar para un equipo de 4 | No se puede escalar cada parte por separado; aceptable para tiendas de una sola sucursal |
| D2 | Dominio puro con puertos | Las reglas de negocio se prueban sin Spring ni base de datos, y no dependen de la tecnología | Hay que escribir interfaces y conectarlas |
| D3 | Entidades JPA separadas del modelo | El dominio queda libre de anotaciones y de las restricciones de JPA | Código de conversión (`fromDomain`, `toDomain`) por cada entidad |
| D4 | H2 en archivo con migraciones Flyway | Nada que instalar; el esquema queda versionado y es igual en todos los computadores | H2 no sirve para muchos usuarios simultáneos; cambiar de motor requeriría revisar los scripts |
| D5 | Notificador detrás de una interfaz, simulado por defecto | Se desarrolla y se prueba sin credenciales de Twilio; activar el real es cambiar una propiedad | El envío real aún no está probado de punta a punta |
| D6 | Spring Security con un proveedor propio y acceso cerrado por defecto | Reutiliza sesión, CSRF y filtros probados, sin duplicar la lógica de login del contrato | Hay que conocer Spring Security para cambiar las reglas |
| D7 | Usuarios iniciales al arrancar, no en una migración | La contraseña no queda escrita en el esquema y se cambia por entorno | Si la base ya existe, cambiar la variable no cambia la contraseña |
| D8 | La fecha se recibe como parámetro (`Clock`) | Las reglas que dependen del tiempo se prueban con fechas fijas | Hay que pasar la fecha en cada llamada |
| D9 | Un JAR ejecutable con nombre fijo | Instalación de un solo archivo; el CI y la documentación no cambian con cada versión | La versión se consulta dentro del JAR, no en su nombre |
| D10 | Twilio por su API REST, sin la librería, con modo de plantilla | Es una sola llamada; se prueba sin red; la cuenta gratuita funciona y la paga no exige cambios de código | En la demo llega una plantilla fija, no el texto del pedido |
| D11 | Tareas programadas apagables y sin lógica propia | Las pruebas no dependen de la hora; lo programado y lo manual hacen exactamente lo mismo | El administrador no ve en pantalla cuándo corrió la última tarea |
| D12 | Reintento automático ante choques de concurrencia | El cajero no ve errores por una venta simultánea, y el stock nunca queda negativo | Una venta puede tardar unos milisegundos más cuando hay choque |
| D13 | Escala de descuentos en una tabla y riesgo calculado en orden FIFO | La política del negocio se cambia en un solo lugar; el riesgo no se subestima con varios lotes | Una tabla fija no se adapta sola a cada producto |

---

## 11. Cómo se verifica la arquitectura

Todas estas comprobaciones corren con `./mvnw verify` y en el CI, en cada pull request y en cada cambio a `main`. Si alguna falla, el pull request no se puede fusionar.

| Qué se verifica | Cómo |
| --- | --- |
| Dirección de las dependencias entre capas | `ArchitectureTest` (ArchUnit) |
| El dominio no importa Spring, JPA, Hibernate ni Twilio | `ArchitectureTest` |
| El dominio no lee el reloj del sistema | `ArchitectureTest` |
| Las reglas del dominio están probadas | JaCoCo: el build falla si la cobertura de líneas de `domain` baja del 80 % |
| Reglas y entidades del dominio | Pruebas unitarias en `domain`, sin Spring |
| Servicios de aplicación | Pruebas con los repositorios en memoria (`fakes`) |
| Mapeo a la base de datos | Pruebas de persistencia con H2 en memoria (`infrastructure.persistence`) |
| Reglas de acceso, login y CSRF | `AccessRulesTest` (todas las pantallas, para los dos roles), `LoginFlowTest`, `PosControllerCashierTest` |
| Historias de usuario de punta a punta | `Us03BarcodeSaleAcceptanceTest`, `Us04DynamicDiscountAcceptanceTest` (pantalla → servicio → base de datos) |
| Ventas simultáneas | `RetryOnConflictTest` |
| Descuentos por vencimiento | `ExpiryRiskCalculatorTest`, `ExpiryDiscountScaleTest`, `ExpiryDiscountCalculatorTest`, `DailyExpiryReviewTest`, `ManualDiscountTest` |
| Twilio y resumen al administrador | `TwilioMessageNotifierTest` (Twilio simulado, sin red), `TwilioNotifierWiringTest`, `AdminSummaryServiceTest`, `ExpiryReviewJobTest` |
| Páginas de error | `ErrorPagesTest` |
| Pantallas | Una prueba con MockMvc por pantalla (`*ScreenTest`, `ReplenishmentControllerTest`, `AdminHomeControllerTest`, `LayoutTest`) |
| Ninguna prueba envía mensajes reales | El `pom.xml` fija `inventiq.notifier=log` para todas las pruebas, aunque la terminal tenga cargadas las variables de Twilio |
| Datos de la demo | `DemoDataTest`, `DemoUsersScriptTest` |

El CI (GitHub Actions, check **Build y pruebas**) además guarda el reporte de cobertura (`reporte-jacoco`) y el ejecutable (`inventiq-jar`). La rama `main` está protegida: los cambios entran solo por pull request aprobado y con el CI en verde.

---

## 12. Pendientes

- **Análisis de reabastecimiento programado** y su parte del resumen al administrador (C13, A14 y A16).
- **Presupuesto en el flujo (FR-06):** priorizar al generar los borradores y mostrar qué se aplaza (C10), y la opción de continuar o aplazar en el pedido (D10).
- **Pedido mínimo (FR-05):** ver y aceptar las sugerencias al abrir un borrador (C11).
- **Auditoría (FR-11):** pantalla para consultarla (D9).
- **Cancelar pedidos** desde la pantalla (D11).
- **NFR-01 y NFR-02:** medir el análisis con 1.000 productos (C12) y los clics para aprobar un pedido (D13).
- **Nombre de la capa de presentación:** unificar `web` y `presentation` en un solo paquete, según los acuerdos del equipo.
- **Gestión de usuarios:** hoy solo existen los dos usuarios iniciales; no hay pantalla para crear usuarios ni para cambiar contraseñas.
