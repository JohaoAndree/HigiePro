# HigiePro

Plataforma full stack de CRM, pedidos, atención al cliente y comercio electrónico para una empresa ficticia. Proyecto académico del curso de Arquitectura de Software, Universidad de Lima (2026).

**Stack:** Java 21, Spring Boot, React, TypeScript, PostgreSQL, Keycloak, Nginx y Docker.

## Qué demuestra

- **Sin sobreventa:** los canales B2B y web compiten por el mismo stock con reservas atómicas.
- **Sin pedidos duplicados:** el checkout es idempotente.
- **Tolerancia a fallas:** dos réplicas del backend y proveedores externos aislados con Resilience4j.
- **Procesos asíncronos:** notificaciones, facturación e indicadores mediante el patrón outbox.
- **Seguridad:** OAuth 2.0/OIDC, control por roles, límite de solicitudes y TLS 1.3.

Las decisiones y el diagrama de contenedores están en [docs/ARQUITECTURA.md](docs/ARQUITECTURA.md).

## Autoría

Trabajo en equipo de 5 personas. Un compañero desarrolló el prototipo base, que incluía los módulos principales, las dos aplicaciones web y el laboratorio de pruebas. Corresponde al primer commit.

Sobre esa base, [Johao Gutiérrez](https://github.com/JohaoAndree) realizó la refactorización y estabilización:

- Alineó el backend, el worker y el esquema de base de datos con la arquitectura documentada.
- Protegió las integraciones del worker con timeout, reintentos, circuit breaker y bulkhead.
- Agregó el respaldo y la restauración verificada de PostgreSQL.
- Amplió las pruebas de backend y worker de 12 a 27, con integración en Testcontainers.
- Habilitó el Libro de Reclamaciones público y reforzó la configuración de Nginx y Keycloak.

La refactorización se hizo con agentes de IA (Gemini para arquitectura e implementación, Claude para auditoría) y revisión humana de los cambios.

## Ejecución

**Requisitos:** Windows con PowerShell, Docker Desktop (8 GB de RAM recomendados) y el puerto 443 libre. Java y Maven no hacen falta: todo se compila en Docker.

```powershell
.\demo.ps1 normal
```

El primer arranque crea `.env` a partir de `.env.example`, genera un certificado local, construye las imágenes y ejecuta un pedido de prueba por cada canal. El navegador avisará que el certificado es autofirmado.

| Aplicación | URL |
|---|---|
| Back-office | https://localhost/ |
| Tienda | https://localhost/tienda/ |
| Laboratorio técnico | https://localhost/laboratorio |
| Proveedores simulados | https://localhost/simuladores/ |

**Usuarios de demostración** (contraseña `Demo2026!`):

| Usuario | Rol |
|---|---|
| `ejecutivo.lima` | Comercial |
| `almacen.lima` | Almacén |
| `supervisor.postventa` | Atención y supervisión |
| `gerente.general` | Gerencia |
| `cliente-6` | Cliente de la tienda |
| `demo.tecnico` | Laboratorio |

> Las credenciales, claves y datos son ficticios y solo sirven para la demo local.

**Otros comandos:**

```powershell
.\demo.ps1 estado              # contenedores y URL
.\demo.ps1 parar               # detiene y conserva los datos
.\demo.ps1 limpiar -Confirmar  # elimina contenedores y datos
```

## Pruebas

| Tipo | Cantidad | Comando |
|---|---|---|
| Reglas de arquitectura (ArchUnit) | 9 | Al construir las imágenes |
| Reglas de dominio | 9 | Al construir las imágenes |
| Worker | 6 | Al construir las imágenes |
| Integración con PostgreSQL (Testcontainers) | 3 | `mvn -B verify` en `backend/` (Java 21, Maven y Docker) |
| Interfaz (Playwright) | — | `.\demo.ps1 pruebas-ui` (Node.js 22) |
| Escenarios de concurrencia e idempotencia | 3 | `.\demo.ps1 concurrencia` |
| Caída de una réplica | — | `.\demo.ps1 escenario alta-disponibilidad` |
| Carga (k6) | — | `.\demo.ps1 carga -Vus 20 -Duracion 60s` |

Los resultados de los escenarios se guardan en `evidencias/`, que no se versiona.

## Estructura

| Carpeta | Contenido |
|---|---|
| `backend/` | Monolito modular y migraciones Flyway |
| `worker/` | Eventos, notificaciones, facturación y sincronización de stock |
| `frontend-backoffice/`, `frontend-storefront/` | Aplicaciones React |
| `infra/` | Nginx, Keycloak y respaldos de PostgreSQL |
| `simuladores/` | Proveedores externos ficticios |
| `laboratorio/` | Escenarios técnicos de la demo |
| `pruebas/` | Playwright y k6 |
| `semillas/` | Datos de carga reproducibles |
