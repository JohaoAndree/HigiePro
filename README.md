# HigiePro · Demo grupal (grupo 4)

Plataforma integrada de HigiePro Comercial (ficticia) con sus cinco módulos: **CRM**, **Pedidos**, **Atención al cliente**, **E-commerce** y **Notificaciones/Dashboard**. Corre completa en una PC con Windows y Docker. Todos los datos, documentos, correos, pagos y proveedores externos son **ficticios o simulados**: no se piden datos de tarjeta y ningún mensaje sale de la computadora.

> **Todos los comandos se ejecutan en PowerShell desde la carpeta `codigo/`.**

## 1. Requisitos (versiones verificadas)

| Componente | Versión verificada | Para qué |
|---|---|---|
| Windows 11 Pro + Windows PowerShell 5.1 | 10.0.26300 | `demo.ps1` (también funciona en PowerShell 7) |
| Docker Desktop (motor) / Docker Compose | 29.x / 5.x | Toda la aplicación; recursos recomendados: 8 GB de RAM y 12 CPU |
| Node.js | 22.11.0 | Solo para las pruebas de interfaz (Playwright 1.65.2 + Chromium) y la matriz |

No hace falta Java ni Maven en la PC: el backend y el worker se compilan **dentro** de Docker con Temurin 21 (Spring Boot 3.5.6). Imágenes usadas: PostgreSQL 16 (16-alpine), Keycloak 25.0 (política de contraseñas Argon2), Nginx 1.25, Node 22 (frontends, simuladores y laboratorio), Mailpit y k6 0.50.0.

Puerto que debe estar libre en `127.0.0.1`: **443** (Nginx con TLSv1.3 exclusivo; el puerto interno `:8443` y PostgreSQL quedan aislados en la red Docker).

## 2. Arrancar

```powershell
cd "$env:USERPROFILE\Desktop\PROYECTO FINAL\codigo"
.\demo.ps1 normal
```

La primera vez construye las imágenes (varios minutos, según la conexión). Después espera a que todo esté saludable, muestra las URLs y ejecuta una **prueba rápida** de punta a punta: un pedido B2B que llega a ENTREGADO y una compra web pagada en la pasarela ficticia, con la evidencia en `evidencias\AAAAMMDD_NORMAL\`.

Si PowerShell bloquea el script: `powershell -ExecutionPolicy Bypass -File .\demo.ps1 normal`.

## 3. URLs y cuentas de demostración

| Qué | URL |
|---|---|
| Back-office (CRM, pedidos, atención, notificaciones, dashboard) | https://localhost/ |
| Tienda web (adaptada a celular) | https://localhost/tienda/ |
| Laboratorio técnico (escenarios de calidad) | https://localhost/laboratorio |
| Receptores locales (mensajes, comprobantes, pagos ficticios) | https://localhost/simuladores/ |
| Consola de Keycloak | https://localhost/auth/admin/ (`admin` / `admin_local_2026`) |

El certificado HTTPS es local (autofirmado): el navegador mostrará «La conexión no es privada» → **Configuración avanzada → Continuar a localhost**. Opcional: `.\demo.ps1 certificado` instala la CA local de la demo en *su* almacén de certificados de Windows (pide confirmación; no se ejecutó en la verificación).

**Contraseña de todas las cuentas: `Demo2026!`**

| Usuario | Persona (ficticia) | Rol | Qué puede hacer |
|---|---|---|---|
| `ejecutivo.lima` | Carla Mendoza | Comercial | Clientes, pedidos B2B, consultas e incidencias |
| `ejecutivo2.lima` | Diego Salazar | Comercial | Igual que el anterior (pruebas de edición simultánea) |
| `supervisor.ventas` | Patricia Rojas | Comercial + Supervisor de ventas | Además: cancelar pedidos confirmados |
| `almacen.lima` | Miguel Cárdenas | Almacén | Preparación, despacho y entrega |
| `finanzas` | Elena Soto | Finanzas | Consulta de clientes y pedidos |
| `atencion.lima` / `atencion2.lima` | Ana Torres / Luis Paredes | Atención | Casos, reclamos, respuestas |
| `supervisor.postventa` | Rocío Vega | Atención + Supervisor postventa | Cierre de casos, motivos |
| `gerente.comercial` | Javier Núñez | Gerencia comercial | Dashboard, indicadores, campañas, publicación |
| `gerente.general` | María Fernández | Gerencia general | Dashboard y consultas |
| `cliente-6` / `cliente-7` / `cliente-8` | Lucía Ramos (Lima) / Jorge Huamán (Arequipa) / Rosa Delgado (Lima) | Cliente B2C | Tienda: carrito, compra, mis pedidos, Libro de Reclamaciones |
| `demo.tecnico` | Equipo de demo | Técnico de demo | **Solo** el Laboratorio (controles técnicos) |

## 4. Prueba principal: dos canales compiten por 5 unidades

**Desde el navegador** (use dos ventanas: una normal y otra InPrivate/incógnito, porque cada ventana mantiene una sola sesión):

1. Ventana InPrivate → https://localhost/laboratorio → `demo.tecnico` / `Demo2026!`.
2. En «Escenarios de calidad», fila **Dos canales compiten por 5 unidades** → **Ejecutar**. El laboratorio crea un lote nuevo con **5 unidades físicas y 0 reservas**; la ejecutiva B2B (`ejecutivo.lima`, Clínica Vida Plena) confirma 4 unidades y la compradora web (`cliente-6`, Lucía Ramos) genera su pedido de 4 unidades **en el mismo instante** (barrera común), por las rutas normales de la API. Nadie decide de antemano quién gana.
3. Resultado: una tarjeta **CONFIRMADO** y otra **RECHAZADO · STOCK_INSUFICIENTE**, la barra «4 reservadas · 1 disponible», los criterios marcados y la verificación en PostgreSQL (físico 5, reservado 4, disponible 1, `sin_sobreventa = true`), con la consulta SQL usada.
4. **Abrir pedido ganador** (en la ventana normal, inicie sesión como `ejecutivo.lima`): historial con usuario, fecha, estado anterior/nuevo y canal; reservas y eventos.
5. **Abrir ficha del cliente ganador**: se abre en la pestaña *Pedidos* con el pedido nuevo arriba.
6. **Receptor de notificaciones** (https://localhost/simuladores/): el mensaje de confirmación entregado una sola vez.
7. Variante: fila **Carrera con línea adicional sin stock** → el pedido B2B lleva además una línea agotada y se rechaza **completo**, sin reservas parciales.

**Desde PowerShell:** `.\demo.ps1 concurrencia` ejecuta la carrera, la variante con línea sin stock y la idempotencia, e imprime cada criterio.

## 5. Las cuatro configuraciones

| Configuración | Comando | Qué cambia |
|---|---|---|
| CORE (sin perfil) | `docker compose up -d` | 6 servicios core activos por defecto (`db`, `auth`, `backend-1`, `backend-2` con `INVENTARIO_BULKHEAD_MAX=10` por réplica, `worker`, `proxy` con `VITE_DEMO_HABILITADA=false`) |
| NORMAL / DEMO | `.\demo.ps1 normal` | Activa el perfil `demo` (`higiepro-simuladores`, `higiepro-mailpit`, `higiepro-laboratorio`) con 2 réplicas del backend (bulkhead `10` por réplica) y compila el back-office con `VITE_DEMO_HABILITADA=true` |
| CONCURRENCIA Y CARGA | `.\demo.ps1 concurrencia` · `.\demo.ps1 carga -Vus 20 -Duracion 60s` | Carrera con barrera común; k6 bajo perfil `test` contra `:8443` con la semilla reproducible |
| ALTA DISPONIBILIDAD | `.\demo.ps1 ha` → `.\demo.ps1 escenario alta-disponibilidad -Falla matar` (también `detener`, `falla-proceso` o `-Rolling`) | Verifica el balanceo entre las 2 réplicas activas (bulkhead `10` por réplica); el escenario detiene una réplica bajo tráfico, mide y la restaura |
| PROVEEDOR DEGRADADO | `.\demo.ps1 degradado -Proveedor mensajeria -Modo caido` (modos `normal`, `lento`, `caido`; proveedores `mensajeria`, `inventario`, `facturacion`) · `.\demo.ps1 degradado -Adaptador MENSAJERIA_B` | Interrumpe un simulador o cambia al segundo adaptador compatible sin redesplegar |

Volver a NORMAL desde HA: `.\demo.ps1 normal`. Las imágenes se reutilizan; solo se reconstruye lo que cambió.

Otros escenarios del laboratorio (también con botón en el Laboratorio): `idempotencia`, `edicion-concurrente`, `revalidacion-checkout`, `trazabilidad`, `atencion-y-crm`, `recorrido-funcional`, `resiliencia -Proveedor inventario -Modo caido`, `notificaciones`, `inventario-legado`, `seguridad`, `modificabilidad`, `sustitucion-proveedor`, `limite-solicitudes`:

```powershell
.\demo.ps1 escenario seguridad
```

## 6. Pruebas automáticas y evidencias

| Comando | Qué ejecuta | Evidencia |
|---|---|---|
| `.\demo.ps1 prueba-rapida` | Pedido B2B completo + compra web pagada | `evidencias\AAAAMMDD_<CONFIG>\*_prueba-rapida.json` |
| `.\demo.ps1 escenario <nombre>` | Un escenario de calidad con mecanismos reales | `evidencias\AAAAMMDD_<CONFIG>\*.json` |
| `.\demo.ps1 carga -Vus 20 -Duracion 60s` | k6: p95 por operación vs. umbrales de 3.5 | `evidencias\AAAAMMDD_CARGA\*_carga-k6.md/.json` |
| `.\demo.ps1 pruebas-ui` | Playwright (Chromium): roles, formularios, tiempos en el navegador, escena principal y tienda en celular | `evidencias\AAAAMMDD_UI\` (capturas, JSON, informe HTML) |
| `.\demo.ps1 matriz` | Recalcula la matriz **solo** a partir de las evidencias | `docs\MATRIZ-COBERTURA.md` |

La primera vez, `pruebas-ui` instala Playwright y descarga Chromium (una sola vez). La **usabilidad con personas** no se automatiza: use las hojas de `docs\usabilidad\TAREAS-USABILIDAD.md`.

## 7. Estado, parada, recuperación y limpieza

Todos estos comandos actúan **solo** sobre el proyecto Docker `higiepro` (no tocan otros contenedores, como el laboratorio de Gateway Routing).

| Comando | Efecto |
|---|---|
| `.\demo.ps1 estado` | Contenedores del proyecto y URLs |
| `.\demo.ps1 parar` | Detiene los contenedores; **conserva** los datos |
| `.\demo.ps1 recuperar` | Arranca lo detenido, devuelve simuladores a «normal», adaptadores por defecto y reloj ×1 |
| `.\demo.ps1 nueva-ejecucion` | Prepara una ejecución nueva **sin borrar** el trabajo anterior (los escenarios usan lotes y claves nuevas) |
| `.\demo.ps1 limpiar -Confirmar` | Borra contenedores, red y volumen de datos del proyecto (las evidencias en `evidencias\` se conservan); el siguiente `.\demo.ps1 normal` vuelve a la semilla pequeña |

## 8. Problemas frecuentes

- **«docker no se reconoce» o errores de conexión:** abra Docker Desktop y espere a «Engine running».
- **El puerto 443 está ocupado:** detenga el otro servidor web local (IIS, otro Nginx/Apache) y vuelva a ejecutar `.\demo.ps1 normal`. La demo está configurada para `https://localhost` (Keycloak y las URL de retorno dependen de esa dirección).
- **Pantalla «Conectando con el proveedor de identidad…» que no avanza:** Keycloak todavía está arrancando; espere unos segundos y recargue.
- **Un escenario quedó a medias** (proveedor caído, réplica detenida): `.\demo.ps1 recuperar`.
- **Ver registros:** `docker compose -p higiepro logs -f higiepro-backend-1` (o `higiepro-worker`, `higiepro-laboratorio`).

## 9. Estructura

| Carpeta | Contenido |
|---|---|
| `backend/` | Spring Boot 3.5 (Java 21): monolito modular `clientes`, `pedidos`, `atencion`, `ecommerce`, `notificaciones`, `dashboard`, `integracion`; Flyway V1–V9 |
| `worker/` | Procesador de eventos (outbox), notificaciones con reintentos, facturación, proyecciones de CRM y dashboard |
| `frontend-backoffice/`, `frontend-storefront/` | React 18 + TypeScript + Vite |
| `infra/` | Nginx (TLSv1.3 exclusivo en `:443`, balanceo, límites), Keycloak 25 (realm `higiepro` con Argon2), PostgreSQL (`init/` y respaldos `infra/db/backup.sh`, `infra/db/restore.sh`) |
| `simuladores/` | Inventario legado, WMS, mensajería A y B, facturación y pasarela de pago **ficticios** |
| `laboratorio/` | Controles técnicos de la demo y escenarios de calidad con evidencia |
| `pruebas/` | `k6/` (carga) y `ui/` (Playwright) |
| `semillas/` | Semilla de carga reproducible |
| `docs/` | Matriz de cobertura, guía de grabación, decisiones y supuestos, hojas de usabilidad |
| `evidencias/` | Resultados de cada ejecución, por fecha y configuración |
