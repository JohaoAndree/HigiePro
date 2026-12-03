-- HigiePro · V1: esquemas por módulo (4.6.3), seguridad e integración.
CREATE EXTENSION IF NOT EXISTS pg_trgm;

CREATE SCHEMA IF NOT EXISTS seguridad;
CREATE SCHEMA IF NOT EXISTS crm;
CREATE SCHEMA IF NOT EXISTS pedidos;
CREATE SCHEMA IF NOT EXISTS atencion;
CREATE SCHEMA IF NOT EXISTS ecommerce;
CREATE SCHEMA IF NOT EXISTS notificaciones;
CREATE SCHEMA IF NOT EXISTS dashboard;
CREATE SCHEMA IF NOT EXISTS integracion;

-- ---------------------------------------------------------------- seguridad
-- Bitácora de accesos rechazados (ESCC-05). Solo adición (ver V8).
CREATE TABLE seguridad.bitacora_acceso (
    id          BIGSERIAL PRIMARY KEY,
    usuario     VARCHAR(80),
    roles       VARCHAR(300),
    metodo      VARCHAR(10)  NOT NULL,
    ruta        VARCHAR(300) NOT NULL,
    resultado   SMALLINT     NOT NULL,
    motivo      VARCHAR(300),
    ip          VARCHAR(60),
    instancia   VARCHAR(30),
    fecha_hora  TIMESTAMPTZ  NOT NULL DEFAULT clock_timestamp()
);
CREATE INDEX ix_bitacora_acceso_fecha ON seguridad.bitacora_acceso (fecha_hora DESC);

-- ---------------------------------------------------------------- integracion
-- Copia del maestro de productos y precios vigentes de la herramienta comercial (RES-09).
CREATE TABLE integracion.producto (
    sku                    VARCHAR(30) PRIMARY KEY,
    nombre                 VARCHAR(150) NOT NULL,
    descripcion            VARCHAR(500),
    categoria              VARCHAR(60)  NOT NULL,
    marca                  VARCHAR(60),
    presentacion           VARCHAR(60)  NOT NULL,
    unidad                 VARCHAR(20)  NOT NULL,
    icono                  VARCHAR(16),
    precio_vigente         NUMERIC(10,2) NOT NULL CHECK (precio_vigente > 0),
    precio_actualizado_en  TIMESTAMPTZ  NOT NULL DEFAULT now(),
    precio_actualizado_por VARCHAR(80)  NOT NULL DEFAULT 'sistema',
    activo                 BOOLEAN      NOT NULL DEFAULT true,
    fuente                 VARCHAR(40)  NOT NULL DEFAULT 'HERRAMIENTA_COMERCIAL'
);

-- Transacciones con la pasarela externa: solo referencia y estado (RES-03, sin PAN/CVV).
CREATE TABLE integracion.transaccion_pago (
    id                    BIGSERIAL PRIMARY KEY,
    referencia            VARCHAR(40)  NOT NULL UNIQUE,
    pedido_id             BIGINT       NOT NULL,
    pedido_codigo         VARCHAR(20)  NOT NULL,
    cliente_id            BIGINT       NOT NULL,
    monto                 NUMERIC(12,2) NOT NULL,
    estado                VARCHAR(12)  NOT NULL CHECK (estado IN ('INICIADA','APROBADA','RECHAZADA')),
    id_pasarela           VARCHAR(60),
    callbacks_recibidos   INT          NOT NULL DEFAULT 0,
    callbacks_duplicados  INT          NOT NULL DEFAULT 0,
    creada_en             TIMESTAMPTZ  NOT NULL DEFAULT clock_timestamp(),
    actualizada_en        TIMESTAMPTZ  NOT NULL DEFAULT clock_timestamp()
);
CREATE INDEX ix_transaccion_pago_pedido ON integracion.transaccion_pago (pedido_id);

-- Solicitudes de facturación delegadas al sistema homologado (RES-04).
CREATE TABLE integracion.solicitud_facturacion (
    id                  BIGSERIAL PRIMARY KEY,
    pedido_id           BIGINT       NOT NULL UNIQUE,
    pedido_codigo       VARCHAR(20)  NOT NULL,
    evento_id           UUID         NOT NULL UNIQUE,
    cliente_id          BIGINT       NOT NULL,
    monto               NUMERIC(12,2) NOT NULL,
    estado              VARCHAR(20)  NOT NULL CHECK (estado IN ('PENDIENTE','ENVIANDO','PENDIENTE_REINTENTO','EMITIDA','FALLIDA')),
    intentos            INT          NOT NULL DEFAULT 0,
    proximo_intento_en  TIMESTAMPTZ  NOT NULL DEFAULT clock_timestamp(),
    comprobante         VARCHAR(30),
    ultimo_error        VARCHAR(300),
    evento_creado_en    TIMESTAMPTZ,
    creado_en           TIMESTAMPTZ  NOT NULL DEFAULT clock_timestamp(),
    emitido_en          TIMESTAMPTZ,
    actualizado_en      TIMESTAMPTZ  NOT NULL DEFAULT clock_timestamp()
);
CREATE INDEX ix_facturacion_cola ON integracion.solicitud_facturacion (proximo_intento_en)
    WHERE estado IN ('PENDIENTE','PENDIENTE_REINTENTO');

-- Bitácora de llamadas a sistemas externos (duración, resultado, adaptador e instancia).
CREATE TABLE integracion.log_integracion (
    id           BIGSERIAL PRIMARY KEY,
    servicio     VARCHAR(20)  NOT NULL,
    operacion    VARCHAR(40)  NOT NULL,
    adaptador    VARCHAR(30),
    resultado    VARCHAR(25)  NOT NULL,
    duracion_ms  INT,
    detalle      VARCHAR(500),
    instancia    VARCHAR(30),
    fecha_hora   TIMESTAMPTZ  NOT NULL DEFAULT clock_timestamp()
);
CREATE INDEX ix_log_integracion ON integracion.log_integracion (servicio, fecha_hora DESC);

-- Adaptador activo por servicio externo (ESCC-17: sustitución por configuración).
CREATE TABLE integracion.config_proveedor (
    servicio                 VARCHAR(20) PRIMARY KEY,
    adaptador_activo         VARCHAR(30) NOT NULL,
    adaptadores_disponibles  VARCHAR(200) NOT NULL,
    actualizado_por          VARCHAR(80) NOT NULL DEFAULT 'sistema',
    actualizado_en           TIMESTAMPTZ NOT NULL DEFAULT now()
);
INSERT INTO integracion.config_proveedor (servicio, adaptador_activo, adaptadores_disponibles) VALUES
    ('INVENTARIO',  'LEGADO',       'LEGADO,WMS'),
    ('MENSAJERIA',  'MENSAJERIA_A', 'MENSAJERIA_A,MENSAJERIA_B'),
    ('FACTURACION', 'SUNAT_LOCAL',  'SUNAT_LOCAL');

-- Parámetros operativos enlazados en ejecución (4.2 D6, 4.5 D6).
CREATE TABLE integracion.parametro (
    clave            VARCHAR(40)  PRIMARY KEY,
    valor            VARCHAR(100) NOT NULL,
    descripcion      VARCHAR(300),
    actualizado_por  VARCHAR(80)  NOT NULL DEFAULT 'sistema',
    actualizado_en   TIMESTAMPTZ  NOT NULL DEFAULT now()
);
INSERT INTO integracion.parametro (clave, valor, descripcion) VALUES
    ('RELOJ_FACTOR', '1', 'Factor de aceleración del reloj de demo (1 = tiempo real). Divide esperas de reintento y vencimiento de reservas web.'),
    ('RESERVA_WEB_MINUTOS', '30', 'Vigencia de la reserva de un pedido web PENDIENTE_PAGO (valor propuesto por validar, 4.2 D2).'),
    ('REINTENTOS_MINUTOS', '1,2,5,10,30', 'Calendario de reintentos hacia proveedores externos (4.5 D2, valor propuesto por validar).');

-- Deduplicación del consumidor de facturación (4.6.2 §4).
CREATE TABLE integracion.evento_procesado (
    evento_id     UUID        NOT NULL,
    consumidor    VARCHAR(40) NOT NULL,
    procesado_en  TIMESTAMPTZ NOT NULL DEFAULT clock_timestamp(),
    PRIMARY KEY (evento_id, consumidor)
);
