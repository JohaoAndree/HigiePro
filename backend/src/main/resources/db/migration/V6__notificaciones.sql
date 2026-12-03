-- HigiePro · V6: Módulo 5A — Notificaciones (4.5 Decisión 3).
CREATE TABLE notificaciones.plantilla_notificacion (
    tipo     VARCHAR(40)   NOT NULL,
    canal    VARCHAR(10)   NOT NULL,
    asunto   VARCHAR(200)  NOT NULL,
    cuerpo   VARCHAR(2000) NOT NULL,
    activo   BOOLEAN       NOT NULL DEFAULT true,
    PRIMARY KEY (tipo, canal)
);

CREATE TABLE notificaciones.preferencia_cliente (
    cliente_id          BIGINT      PRIMARY KEY,
    acepta_promociones  BOOLEAN     NOT NULL DEFAULT false,
    consentimiento_en   TIMESTAMPTZ,
    canal_preferido     VARCHAR(10) NOT NULL DEFAULT 'EMAIL'
);

CREATE TABLE notificaciones.campana (
    id               BIGSERIAL     PRIMARY KEY,
    nombre           VARCHAR(120)  NOT NULL,
    segmento_id      BIGINT        NOT NULL,
    segmento_nombre  VARCHAR(120)  NOT NULL,
    asunto           VARCHAR(200)  NOT NULL,
    mensaje          VARCHAR(1000) NOT NULL,
    vigente_hasta    DATE          NOT NULL,
    destinatarios    INT           NOT NULL DEFAULT 0,
    omitidos_sin_consentimiento INT NOT NULL DEFAULT 0,
    creada_por       VARCHAR(80)   NOT NULL,
    creada_en        TIMESTAMPTZ   NOT NULL DEFAULT clock_timestamp()
);

-- UNIQUE(evento_id, canal): un evento confirmado genera a lo sumo una notificación por canal (ESC-ND-05).
CREATE TABLE notificaciones.notificacion (
    id                    BIGSERIAL     PRIMARY KEY,
    evento_id             UUID          NOT NULL,
    canal                 VARCHAR(10)   NOT NULL CHECK (canal IN ('EMAIL','SMS')),
    tipo                  VARCHAR(40)   NOT NULL,
    categoria             VARCHAR(15)   NOT NULL CHECK (categoria IN ('TRANSACCIONAL','PROMOCIONAL')),
    prioridad             SMALLINT      NOT NULL DEFAULT 1,
    cliente_id            BIGINT        NOT NULL,
    destinatario          VARCHAR(150)  NOT NULL,
    asunto                VARCHAR(200)  NOT NULL,
    cuerpo                VARCHAR(2000) NOT NULL,
    referencia            VARCHAR(40),
    estado                VARCHAR(20)   NOT NULL CHECK (estado IN ('ENCOLADA','ENVIANDO','PENDIENTE_REINTENTO','ENTREGADA','FALLIDA')),
    intentos              INT           NOT NULL DEFAULT 0,
    proximo_intento_en    TIMESTAMPTZ   NOT NULL DEFAULT clock_timestamp(),
    ultimo_error          VARCHAR(300),
    proveedor             VARCHAR(30),
    id_mensaje_proveedor  VARCHAR(60),
    reloj_factor          NUMERIC(8,2)  NOT NULL DEFAULT 1,
    evento_creado_en      TIMESTAMPTZ,
    encolada_en           TIMESTAMPTZ   NOT NULL DEFAULT clock_timestamp(),
    entregada_en          TIMESTAMPTZ,
    actualizada_en        TIMESTAMPTZ   NOT NULL DEFAULT clock_timestamp(),
    CONSTRAINT uq_notificacion_evento_canal UNIQUE (evento_id, canal)
);
CREATE INDEX ix_notificacion_cola    ON notificaciones.notificacion (prioridad, proximo_intento_en) WHERE estado IN ('ENCOLADA','PENDIENTE_REINTENTO');
CREATE INDEX ix_notificacion_cliente ON notificaciones.notificacion (cliente_id, encolada_en DESC);

-- Bitácora de intentos de envío: solo adición (ESC-ND-08).
CREATE TABLE notificaciones.bitacora_envio (
    id               BIGSERIAL    PRIMARY KEY,
    notificacion_id  BIGINT       NOT NULL REFERENCES notificaciones.notificacion (id),
    intento          INT          NOT NULL,
    proveedor        VARCHAR(30)  NOT NULL,
    resultado        VARCHAR(20)  NOT NULL,
    detalle          VARCHAR(300),
    duracion_ms      INT,
    destinatario     VARCHAR(150) NOT NULL,
    fecha_hora       TIMESTAMPTZ  NOT NULL DEFAULT clock_timestamp()
);
CREATE INDEX ix_bitacora_envio ON notificaciones.bitacora_envio (notificacion_id, fecha_hora);

CREATE TABLE notificaciones.evento_procesado (
    evento_id     UUID        NOT NULL,
    consumidor    VARCHAR(40) NOT NULL,
    procesado_en  TIMESTAMPTZ NOT NULL DEFAULT clock_timestamp(),
    PRIMARY KEY (evento_id, consumidor)
);
