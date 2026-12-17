# Arquitectura

HigiePro es un monolito modular con un worker asíncrono y dos aplicaciones web. La arquitectura se diseñó con ADD (Attribute-Driven Design) a partir de escenarios de calidad. Todos los datos, proveedores y pagos son ficticios.

## Contenedores (C4, nivel 2)

```mermaid
flowchart TB
    INT["Usuarios internos"]
    WEB["Clientes web"]

    subgraph SYS["HigiePro (Docker Compose)"]
        NGX["Nginx<br/>TLS 1.3, balanceo, límite de solicitudes"]
        BO["Back-office<br/>React, TypeScript"]
        SF["Tienda<br/>React, TypeScript"]
        AUTH["Keycloak<br/>OAuth 2.0 / OIDC, roles"]
        BE1["Backend, réplica 1<br/>Spring Boot"]
        BE2["Backend, réplica 2<br/>Spring Boot"]
        WK["Worker<br/>Spring Boot"]
        DB[("PostgreSQL 16<br/>8 esquemas, Flyway")]
    end

    EXT["Proveedores simulados<br/>inventario, mensajería, facturación y pagos"]

    INT & WEB -- HTTPS --> NGX
    NGX -. contenido estático .-> BO & SF
    NGX --> AUTH
    NGX -- round-robin --> BE1 & BE2
    BE1 & BE2 --> DB
    WK -- lee el outbox --> DB
    BE1 & BE2 & WK --> EXT
```

## Módulos del backend

| Módulo | Responsabilidad |
|---|---|
| `clientes` | CRM: ficha, búsqueda y segmentación |
| `pedidos` | Ciclo de vida del pedido, stock y reservas |
| `atencion` | Casos postventa y Libro de Reclamaciones |
| `ecommerce` | Catálogo, carrito, checkout y pagos |
| `notificaciones` | Consulta del historial de mensajes |
| `dashboard` | Indicadores a partir de tablas de hechos |
| `integracion` | Adaptadores de sistemas externos |
| `seguridad` | Roles, acceso por propietario y bitácora |

Los módulos se comunican solo por sus paquetes `api`. ArchUnit verifica esta regla en cada compilación.

## Decisiones principales

| Problema | Decisión |
|---|---|
| Sobreventa entre canales | Reserva atómica con `UPDATE` condicional y restricción `CHECK (reservado <= fisico)` |
| Pedidos web duplicados | Clave de idempotencia única en base de datos |
| Ediciones simultáneas | Bloqueo optimista con columna de versión |
| Pérdida de eventos | Patrón outbox: el evento se guarda en la misma transacción que el cambio |
| Eventos repetidos | Registro de eventos procesados por consumidor |
| Proveedores lentos o caídos | Timeout, reintentos, circuit breaker y bulkhead con Resilience4j |
| Mensajes fallidos | Reintentos a los 1, 2, 5, 10 y 30 minutos |
| Caída de una réplica | Dos réplicas sin estado detrás de Nginx, con chequeos de salud |
| Pérdida de datos | Respaldo con `pg_dump`, suma SHA-256 y rotación; la restauración valida la suma y los 8 esquemas |
| Cambio de proveedor | Adaptadores intercambiables detrás de un puerto común |

## Escenarios de calidad

Los comentarios del código citan estos códigos (`ESCC`). Otras referencias numéricas, como `7.2` o `0.4.3`, apuntan al informe académico original, que no forma parte de este repositorio.

| Código | Escenario |
|---|---|
| ESCC-01, 02, 03 | Rendimiento de consultas, registros y notificaciones |
| ESCC-04 | Alta disponibilidad |
| ESCC-05 | Control de acceso por roles |
| ESCC-06 | Concurrencia en edición |
| ESCC-07 | Revalidación de precio y stock en el checkout |
| ESCC-08 | Cierre de atenciones solo con respuesta registrada |
| ESCC-09 | Prevención de sobreventa |
| ESCC-10 | Idempotencia de pedidos web |
| ESCC-11 | Interoperabilidad con el inventario legado |
| ESCC-12 | Resiliencia ante integraciones externas |
| ESCC-13 | Notificaciones sin duplicar |
| ESCC-14 | Trazabilidad y auditoría |
| ESCC-15 | Usabilidad |
| ESCC-16 | Cambio de reglas e indicadores por configuración |
| ESCC-17 | Sustitución de proveedores |
| ESCC-18 | Interoperabilidad entre módulos |

## Límites conocidos

- Es una demo local: no está desplegada ni preparada para producción.
- Las dos réplicas comparten un solo host y una sola base de datos.
- El laboratorio técnico monta el socket de Docker para simular fallas. Solo se activa con el perfil `demo`.
