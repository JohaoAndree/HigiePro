-- HigiePro · V4: Módulo 3 — Atención al Cliente (4.3 Decisión 3).
CREATE SEQUENCE atencion.caso_id_seq START WITH 1;
CREATE SEQUENCE atencion.caso_codigo_seq START WITH 1;
-- Correlativo legal del Libro de Reclamaciones (RES-02). Decisión del equipo: secuencia nativa (4.3 D4).
CREATE SEQUENCE atencion.reclamo_libro_correlativo_seq START WITH 1;

-- Catálogos parametrizables en ejecución (ESC-ATC-10).
CREATE TABLE atencion.catalogo_tipo_caso (
    codigo           VARCHAR(15)  PRIMARY KEY,
    descripcion      VARCHAR(100) NOT NULL,
    prefijo          VARCHAR(3)   NOT NULL,
    requiere_pedido  BOOLEAN      NOT NULL,
    activo           BOOLEAN      NOT NULL DEFAULT true
);
INSERT INTO atencion.catalogo_tipo_caso VALUES
    ('CONSULTA',   'Consulta del cliente',            'CON', false, true),
    ('RECLAMO',    'Reclamo (Libro de Reclamaciones)', 'REC', false, true),
    ('INCIDENCIA', 'Incidencia de pedido',             'INC', true,  true),
    ('DEVOLUCION', 'Solicitud de devolución',          'DEV', true,  true);

CREATE TABLE atencion.catalogo_motivo (
    id           BIGSERIAL    PRIMARY KEY,
    tipo_caso    VARCHAR(15)  NOT NULL REFERENCES atencion.catalogo_tipo_caso (codigo),
    codigo       VARCHAR(40)  NOT NULL,
    descripcion  VARCHAR(150) NOT NULL,
    activo       BOOLEAN      NOT NULL DEFAULT true,
    creado_por   VARCHAR(80)  NOT NULL DEFAULT 'sistema',
    creado_en    TIMESTAMPTZ  NOT NULL DEFAULT clock_timestamp(),
    CONSTRAINT uq_motivo UNIQUE (tipo_caso, codigo)
);

CREATE TABLE atencion.caso_atencion (
    id                  BIGINT        PRIMARY KEY,
    codigo_caso         VARCHAR(20)   NOT NULL UNIQUE,
    tipo_caso           VARCHAR(15)   NOT NULL REFERENCES atencion.catalogo_tipo_caso (codigo),
    cliente_id          BIGINT        NOT NULL,
    cliente_nombre      VARCHAR(200)  NOT NULL,
    pedido_id           BIGINT,
    pedido_codigo       VARCHAR(20),
    canal_origen        VARCHAR(12)   NOT NULL CHECK (canal_origen IN ('WEB','BACKOFFICE','TELEFONO')),
    motivo_codigo       VARCHAR(40)   NOT NULL,
    motivo_descripcion  VARCHAR(150)  NOT NULL,
    descripcion         VARCHAR(2000) NOT NULL,
    estado              VARCHAR(15)   NOT NULL CHECK (estado IN ('REGISTRADO','EN_EVALUACION','CON_RESPUESTA','CERRADO')),
    prioridad           VARCHAR(5)    NOT NULL CHECK (prioridad IN ('ALTA','MEDIA','BAJA')),
    responsable         VARCHAR(80),
    registrado_por      VARCHAR(80)   NOT NULL,
    fecha_registro      TIMESTAMPTZ   NOT NULL DEFAULT clock_timestamp(),
    actualizado_en      TIMESTAMPTZ   NOT NULL DEFAULT clock_timestamp(),
    cerrado_en          TIMESTAMPTZ,
    cerrado_por         VARCHAR(80),
    resultado_cierre    VARCHAR(500),
    version             INT           NOT NULL DEFAULT 0,
    CONSTRAINT ck_caso_pedido_obligatorio CHECK (tipo_caso NOT IN ('INCIDENCIA','DEVOLUCION') OR pedido_id IS NOT NULL)
);
CREATE INDEX ix_caso_cliente_fecha ON atencion.caso_atencion (cliente_id, fecha_registro DESC);
CREATE INDEX ix_caso_pedido        ON atencion.caso_atencion (pedido_id);
CREATE INDEX ix_caso_estado_fecha  ON atencion.caso_atencion (estado, fecha_registro);

CREATE TABLE atencion.reclamo_libro (
    id                     BIGSERIAL     PRIMARY KEY,
    caso_id                BIGINT        NOT NULL UNIQUE REFERENCES atencion.caso_atencion (id),
    periodo_anual          INT           NOT NULL,
    correlativo_anual      BIGINT        NOT NULL,
    codigo                 VARCHAR(20)   NOT NULL UNIQUE,
    tipo_registro          VARCHAR(8)    NOT NULL CHECK (tipo_registro IN ('RECLAMO','QUEJA')),
    detalle_disconformidad VARCHAR(2000) NOT NULL,
    pedido_consumidor      VARCHAR(1000),
    monto_reclamado        NUMERIC(12,2),
    creado_en              TIMESTAMPTZ   NOT NULL DEFAULT clock_timestamp(),
    version                INT           NOT NULL DEFAULT 0,
    CONSTRAINT uq_libro_correlativo UNIQUE (periodo_anual, correlativo_anual)
);

CREATE TABLE atencion.detalle_devolucion (
    id                   BIGSERIAL    PRIMARY KEY,
    caso_id              BIGINT       NOT NULL REFERENCES atencion.caso_atencion (id),
    sku                  VARCHAR(30)  NOT NULL,
    cantidad_solicitada  INT          NOT NULL CHECK (cantidad_solicitada > 0),
    motivo               VARCHAR(200)
);

-- Respuestas: solo adición (RF3.7).
CREATE TABLE atencion.respuesta_caso (
    id                    BIGSERIAL     PRIMARY KEY,
    caso_id               BIGINT        NOT NULL REFERENCES atencion.caso_atencion (id),
    descripcion_solucion  VARCHAR(2000) NOT NULL,
    usuario               VARCHAR(80)   NOT NULL,
    fecha_hora            TIMESTAMPTZ   NOT NULL DEFAULT clock_timestamp()
);
CREATE INDEX ix_respuesta_caso ON atencion.respuesta_caso (caso_id);

-- Bitácora de estados del caso / reclamo: solo adición (ESC-ATC-08).
CREATE TABLE atencion.bitacora_reclamo (
    id               BIGSERIAL    PRIMARY KEY,
    caso_id          BIGINT       NOT NULL REFERENCES atencion.caso_atencion (id),
    estado_anterior  VARCHAR(15),
    estado_nuevo     VARCHAR(15)  NOT NULL,
    observacion      VARCHAR(500),
    responsable      VARCHAR(80),
    usuario          VARCHAR(80)  NOT NULL,
    canal            VARCHAR(20)  NOT NULL,
    instancia        VARCHAR(30),
    fecha_hora       TIMESTAMPTZ  NOT NULL DEFAULT clock_timestamp()
);
CREATE INDEX ix_bitacora_reclamo ON atencion.bitacora_reclamo (caso_id, fecha_hora);

CREATE TABLE atencion.outbox_evento (
    id              UUID         PRIMARY KEY,
    tipo_evento     VARCHAR(40)  NOT NULL,
    version_payload INT          NOT NULL DEFAULT 1,
    agregado_tipo   VARCHAR(20)  NOT NULL,
    agregado_id     VARCHAR(40)  NOT NULL,
    payload         JSONB        NOT NULL,
    estado          VARCHAR(12)  NOT NULL DEFAULT 'PENDIENTE' CHECK (estado IN ('PENDIENTE','PROCESADO')),
    intentos        INT          NOT NULL DEFAULT 0,
    reprocesos      INT          NOT NULL DEFAULT 0,
    ultimo_error    VARCHAR(500),
    usuario         VARCHAR(80),
    instancia       VARCHAR(30),
    creado_en       TIMESTAMPTZ  NOT NULL DEFAULT clock_timestamp(),
    publicado_en    TIMESTAMPTZ
);
CREATE INDEX ix_atencion_outbox_pend ON atencion.outbox_evento (creado_en) WHERE estado = 'PENDIENTE';
CREATE INDEX ix_atencion_outbox_agr  ON atencion.outbox_evento (agregado_id);
