-- HigiePro · V2: Módulo 1 — Gestión de Clientes y CRM (4.1 Decisión 3).
CREATE SEQUENCE crm.cliente_id_seq START WITH 1001;

CREATE TABLE crm.cliente (
    id                BIGINT       PRIMARY KEY,
    codigo            VARCHAR(20)  NOT NULL UNIQUE,
    tipo_cliente      VARCHAR(3)   NOT NULL CHECK (tipo_cliente IN ('B2B','B2C')),
    tipo_documento    VARCHAR(3)   NOT NULL CHECK (tipo_documento IN ('RUC','DNI','CE')),
    numero_documento  VARCHAR(15)  NOT NULL,
    razon_social      VARCHAR(200) NOT NULL,
    nombre_comercial  VARCHAR(200),
    telefono          VARCHAR(30)  NOT NULL,
    correo            VARCHAR(150) NOT NULL,
    direccion         VARCHAR(250) NOT NULL,
    ciudad            VARCHAR(10)  NOT NULL CHECK (ciudad IN ('LIMA','AREQUIPA')),
    estado            VARCHAR(10)  NOT NULL DEFAULT 'ACTIVO' CHECK (estado IN ('ACTIVO','INACTIVO')),
    creado_en         TIMESTAMPTZ  NOT NULL DEFAULT clock_timestamp(),
    creado_por        VARCHAR(80)  NOT NULL,
    actualizado_en    TIMESTAMPTZ  NOT NULL DEFAULT clock_timestamp(),
    actualizado_por   VARCHAR(80)  NOT NULL,
    version           INT          NOT NULL DEFAULT 0,
    CONSTRAINT uq_cliente_documento UNIQUE (tipo_documento, numero_documento),
    CONSTRAINT ck_cliente_b2b_ruc CHECK (tipo_cliente <> 'B2B' OR tipo_documento = 'RUC'),
    CONSTRAINT ck_cliente_ruc CHECK (tipo_documento <> 'RUC' OR numero_documento ~ '^(10|15|17|20)[0-9]{9}$'),
    CONSTRAINT ck_cliente_dni CHECK (tipo_documento <> 'DNI' OR numero_documento ~ '^[0-9]{8}$')
);
CREATE INDEX ix_cliente_estado_tipo ON crm.cliente (estado, tipo_cliente);
CREATE INDEX ix_cliente_razon_trgm  ON crm.cliente USING gin (razon_social gin_trgm_ops);
CREATE INDEX ix_cliente_nombre_trgm ON crm.cliente USING gin (nombre_comercial gin_trgm_ops);
CREATE INDEX ix_cliente_documento   ON crm.cliente (numero_documento);

CREATE TABLE crm.contacto_cliente (
    id            BIGSERIAL PRIMARY KEY,
    cliente_id    BIGINT       NOT NULL REFERENCES crm.cliente (id),
    nombre        VARCHAR(150) NOT NULL,
    cargo         VARCHAR(100),
    telefono      VARCHAR(30),
    correo        VARCHAR(150),
    es_principal  BOOLEAN      NOT NULL DEFAULT false,
    creado_en     TIMESTAMPTZ  NOT NULL DEFAULT clock_timestamp(),
    creado_por    VARCHAR(80)  NOT NULL
);
CREATE INDEX ix_contacto_cliente ON crm.contacto_cliente (cliente_id);

-- Interacciones comerciales: solo adición (ESC-CRM-08, RF1.5).
CREATE TABLE crm.interaccion_cliente (
    id           BIGSERIAL PRIMARY KEY,
    cliente_id   BIGINT        NOT NULL REFERENCES crm.cliente (id),
    tipo         VARCHAR(12)   NOT NULL CHECK (tipo IN ('LLAMADA','CORREO','REUNION','VISITA','WHATSAPP')),
    descripcion  VARCHAR(1000) NOT NULL,
    usuario      VARCHAR(80)   NOT NULL,
    canal        VARCHAR(20)   NOT NULL DEFAULT 'BACKOFFICE',
    fecha_hora   TIMESTAMPTZ   NOT NULL DEFAULT clock_timestamp()
);
CREATE INDEX ix_interaccion_cliente ON crm.interaccion_cliente (cliente_id, fecha_hora DESC);

-- Auditoría de modificaciones del maestro: solo adición (ESC-CRM-08).
CREATE TABLE crm.historial_cliente (
    id                 BIGSERIAL PRIMARY KEY,
    cliente_id         BIGINT       NOT NULL REFERENCES crm.cliente (id),
    accion             VARCHAR(30)  NOT NULL,
    detalle            JSONB        NOT NULL,
    version_resultante INT          NOT NULL,
    usuario            VARCHAR(80)  NOT NULL,
    canal              VARCHAR(20)  NOT NULL,
    instancia          VARCHAR(30),
    fecha_hora         TIMESTAMPTZ  NOT NULL DEFAULT clock_timestamp()
);
CREATE INDEX ix_historial_cliente ON crm.historial_cliente (cliente_id, fecha_hora DESC);

CREATE TABLE crm.condicion_comercial (
    id              BIGSERIAL PRIMARY KEY,
    cliente_id      BIGINT        NOT NULL REFERENCES crm.cliente (id),
    lista_precio    VARCHAR(60)   NOT NULL,
    descuento_pct   NUMERIC(5,2)  NOT NULL DEFAULT 0 CHECK (descuento_pct >= 0 AND descuento_pct < 50),
    linea_credito   NUMERIC(12,2) NOT NULL DEFAULT 0,
    dias_credito    INT           NOT NULL DEFAULT 0,
    vigente_desde   DATE          NOT NULL,
    vigente_hasta   DATE,
    vigente         BOOLEAN       NOT NULL DEFAULT true
);
CREATE INDEX ix_condicion_cliente ON crm.condicion_comercial (cliente_id) WHERE vigente;

-- Criterios de segmentación configurables en ejecución (RF1.8, ESC-CRM-09).
CREATE TABLE crm.criterio_segmentacion (
    id              BIGSERIAL PRIMARY KEY,
    codigo          VARCHAR(40)  NOT NULL UNIQUE,
    nombre          VARCHAR(120) NOT NULL,
    descripcion     VARCHAR(300),
    regla           JSONB        NOT NULL,
    activo          BOOLEAN      NOT NULL DEFAULT true,
    creado_por      VARCHAR(80)  NOT NULL,
    creado_en       TIMESTAMPTZ  NOT NULL DEFAULT clock_timestamp(),
    actualizado_por VARCHAR(80)  NOT NULL,
    actualizado_en  TIMESTAMPTZ  NOT NULL DEFAULT clock_timestamp(),
    ultimo_calculo_en TIMESTAMPTZ
);

CREATE TABLE crm.cliente_segmento (
    cliente_id        BIGINT      NOT NULL REFERENCES crm.cliente (id),
    criterio_id       BIGINT      NOT NULL REFERENCES crm.criterio_segmentacion (id),
    asignado_en       TIMESTAMPTZ NOT NULL DEFAULT clock_timestamp(),
    asignado_por      VARCHAR(80) NOT NULL,
    PRIMARY KEY (cliente_id, criterio_id)
);

-- Proyecciones alimentadas por eventos de otros módulos (ESC-CRM-07, RF1.4, RF3.8).
CREATE TABLE crm.pedido_cliente (
    pedido_id        BIGINT        PRIMARY KEY,
    cliente_id       BIGINT        NOT NULL,
    codigo_pedido    VARCHAR(20)   NOT NULL,
    canal            VARCHAR(12)   NOT NULL,
    sede             VARCHAR(10)   NOT NULL,
    total            NUMERIC(12,2) NOT NULL,
    estado           VARCHAR(25)   NOT NULL,
    fecha_pedido     TIMESTAMPTZ   NOT NULL,
    fecha_evento     TIMESTAMPTZ   NOT NULL,
    ultimo_evento_id UUID          NOT NULL,
    evento_creado_en TIMESTAMPTZ,
    asociado_en      TIMESTAMPTZ   NOT NULL DEFAULT clock_timestamp(),
    actualizado_en   TIMESTAMPTZ   NOT NULL DEFAULT clock_timestamp()
);
CREATE INDEX ix_pedido_cliente ON crm.pedido_cliente (cliente_id, fecha_pedido DESC);

CREATE TABLE crm.caso_cliente (
    caso_id          BIGINT       PRIMARY KEY,
    cliente_id       BIGINT       NOT NULL,
    codigo_caso      VARCHAR(20)  NOT NULL,
    codigo_libro     VARCHAR(20),
    tipo_caso        VARCHAR(15)  NOT NULL,
    estado           VARCHAR(15)  NOT NULL,
    pedido_codigo    VARCHAR(20),
    motivo           VARCHAR(150),
    fecha_registro   TIMESTAMPTZ  NOT NULL,
    fecha_evento     TIMESTAMPTZ  NOT NULL,
    ultimo_evento_id UUID         NOT NULL,
    asociado_en      TIMESTAMPTZ  NOT NULL DEFAULT clock_timestamp(),
    actualizado_en   TIMESTAMPTZ  NOT NULL DEFAULT clock_timestamp()
);
CREATE INDEX ix_caso_cliente ON crm.caso_cliente (cliente_id, fecha_registro DESC);

-- Bandeja de salida del CRM (ClienteRegistrado / ClienteActualizado).
CREATE TABLE crm.outbox_evento (
    id            UUID         PRIMARY KEY,
    tipo          VARCHAR(40)  NOT NULL,
    agregado_tipo VARCHAR(20)  NOT NULL,
    agregado_id   VARCHAR(40)  NOT NULL,
    payload       JSONB        NOT NULL,
    estado        VARCHAR(12)  NOT NULL DEFAULT 'PENDIENTE' CHECK (estado IN ('PENDIENTE','PUBLICADO')),
    intentos      INT          NOT NULL DEFAULT 0,
    reprocesos    INT          NOT NULL DEFAULT 0,
    ultimo_error  VARCHAR(500),
    usuario       VARCHAR(80),
    instancia     VARCHAR(30),
    creado_en     TIMESTAMPTZ  NOT NULL DEFAULT clock_timestamp(),
    publicado_en  TIMESTAMPTZ
);
CREATE INDEX ix_crm_outbox_pend ON crm.outbox_evento (creado_en) WHERE estado = 'PENDIENTE';

-- Deduplicación del consumidor CRM.
CREATE TABLE crm.evento_procesado (
    evento_id     UUID        NOT NULL,
    consumidor    VARCHAR(40) NOT NULL,
    procesado_en  TIMESTAMPTZ NOT NULL DEFAULT clock_timestamp(),
    PRIMARY KEY (evento_id, consumidor)
);
