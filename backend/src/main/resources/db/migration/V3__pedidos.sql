-- HigiePro · V3: Módulo 2 — Pedidos, disponibilidad y reservas (4.2 Decisión 3).
CREATE SEQUENCE pedidos.pedido_id_seq START WITH 1;
CREATE SEQUENCE pedidos.pedido_codigo_seq START WITH 1;

-- Copia sincronizada del stock físico (dueño: inventario legado, RES-05) + reservas propias.
CREATE TABLE pedidos.stock_producto (
    sku                    VARCHAR(30) NOT NULL,
    sede                   VARCHAR(10) NOT NULL CHECK (sede IN ('LIMA','AREQUIPA')),
    fisico                 INT         NOT NULL CHECK (fisico >= 0),
    reservado              INT         NOT NULL DEFAULT 0 CHECK (reservado >= 0),
    fisico_reportado       INT,
    sincronizado_en        TIMESTAMPTZ,
    fuente                 VARCHAR(30),
    requiere_conciliacion  BOOLEAN     NOT NULL DEFAULT false,
    PRIMARY KEY (sku, sede),
    CONSTRAINT ck_stock_reservado_fisico CHECK (reservado <= fisico)
);

CREATE TABLE pedidos.pedido (
    id                BIGINT        PRIMARY KEY,
    codigo            VARCHAR(20)   NOT NULL UNIQUE,
    cliente_id        BIGINT        NOT NULL,
    cliente_nombre    VARCHAR(200)  NOT NULL,
    tipo_cliente      VARCHAR(3)    NOT NULL,
    canal             VARCHAR(12)   NOT NULL CHECK (canal IN ('B2B','ECOMMERCE','TIENDA')),
    sede              VARCHAR(10)   NOT NULL CHECK (sede IN ('LIMA','AREQUIPA')),
    estado            VARCHAR(25)   NOT NULL CHECK (estado IN ('PENDIENTE','PENDIENTE_PAGO','PENDIENTE_VERIFICACION','CONFIRMADO','EN_PREPARACION','DESPACHADO','ENTREGADO','CANCELADO')),
    total             NUMERIC(12,2) NOT NULL DEFAULT 0 CHECK (total >= 0),
    descuento_pct     NUMERIC(5,2)  NOT NULL DEFAULT 0,
    observacion       VARCHAR(500),
    stock_verificado  BOOLEAN       NOT NULL DEFAULT false,
    clave_operacion   VARCHAR(80)   UNIQUE,
    vence_pago_en     TIMESTAMPTZ,
    creado_en         TIMESTAMPTZ   NOT NULL DEFAULT clock_timestamp(),
    creado_por        VARCHAR(80)   NOT NULL,
    confirmado_en     TIMESTAMPTZ,
    actualizado_en    TIMESTAMPTZ   NOT NULL DEFAULT clock_timestamp(),
    actualizado_por   VARCHAR(80)   NOT NULL,
    version           INT           NOT NULL DEFAULT 0
);
CREATE INDEX ix_pedido_cliente_fecha ON pedidos.pedido (cliente_id, creado_en DESC);
CREATE INDEX ix_pedido_estado_fecha  ON pedidos.pedido (estado, creado_en DESC);
CREATE INDEX ix_pedido_canal_fecha   ON pedidos.pedido (canal, creado_en DESC);
CREATE INDEX ix_pedido_pago_vencido  ON pedidos.pedido (vence_pago_en) WHERE estado = 'PENDIENTE_PAGO';

CREATE TABLE pedidos.detalle_pedido (
    id               BIGSERIAL     PRIMARY KEY,
    pedido_id        BIGINT        NOT NULL REFERENCES pedidos.pedido (id),
    sku              VARCHAR(30)   NOT NULL,
    descripcion      VARCHAR(200)  NOT NULL,
    unidad           VARCHAR(30)   NOT NULL,
    cantidad         INT           NOT NULL CHECK (cantidad > 0),
    precio_lista     NUMERIC(10,2) NOT NULL CHECK (precio_lista >= 0),
    precio_unitario  NUMERIC(10,2) NOT NULL CHECK (precio_unitario >= 0),
    subtotal         NUMERIC(12,2) NOT NULL CHECK (subtotal >= 0),
    CONSTRAINT uq_detalle_pedido_sku UNIQUE (pedido_id, sku)
);

-- Una reserva lógica por línea (UNIQUE pedido+sku): evita reservas redundantes (ESCC-10).
CREATE TABLE pedidos.reserva_stock (
    id                 BIGSERIAL   PRIMARY KEY,
    pedido_id          BIGINT      NOT NULL REFERENCES pedidos.pedido (id),
    sku                VARCHAR(30) NOT NULL,
    sede               VARCHAR(10) NOT NULL,
    cantidad           INT         NOT NULL CHECK (cantidad > 0),
    estado             VARCHAR(12) NOT NULL CHECK (estado IN ('ACTIVA','LIBERADA','CONSUMIDA')),
    creada_en          TIMESTAMPTZ NOT NULL DEFAULT clock_timestamp(),
    vence_en           TIMESTAMPTZ,
    cerrada_en         TIMESTAMPTZ,
    motivo_cierre      VARCHAR(150),
    CONSTRAINT uq_reserva_pedido_sku UNIQUE (pedido_id, sku)
);
CREATE INDEX ix_reserva_activa ON pedidos.reserva_stock (sku, sede) WHERE estado = 'ACTIVA';

-- Historial de estados: solo adición (ESC-PED-09, ESCC-14).
CREATE TABLE pedidos.historial_estado_pedido (
    id               BIGSERIAL    PRIMARY KEY,
    pedido_id        BIGINT       NOT NULL REFERENCES pedidos.pedido (id),
    estado_anterior  VARCHAR(25),
    estado_nuevo     VARCHAR(25)  NOT NULL,
    usuario          VARCHAR(80)  NOT NULL,
    canal            VARCHAR(20)  NOT NULL,
    motivo           VARCHAR(300),
    instancia        VARCHAR(30),
    fecha_hora       TIMESTAMPTZ  NOT NULL DEFAULT clock_timestamp()
);
CREATE INDEX ix_historial_pedido ON pedidos.historial_estado_pedido (pedido_id, fecha_hora);

-- Claves de operación idempotentes (ESCC-10): UNIQUE(clave), retención 24 h.
CREATE TABLE pedidos.clave_operacion (
    clave             VARCHAR(80)  PRIMARY KEY,
    -- La clave se inserta ANTES que el pedido para serializar reintentos concurrentes con la misma clave;
    -- la FK se verifica al confirmar la transacción.
    pedido_id         BIGINT       NOT NULL REFERENCES pedidos.pedido (id) DEFERRABLE INITIALLY DEFERRED,
    cliente_id        BIGINT       NOT NULL,
    huella_contenido  VARCHAR(64)  NOT NULL,
    usos              INT          NOT NULL DEFAULT 1,
    creada_en         TIMESTAMPTZ  NOT NULL DEFAULT clock_timestamp(),
    ultimo_uso_en     TIMESTAMPTZ  NOT NULL DEFAULT clock_timestamp(),
    expira_en         TIMESTAMPTZ  NOT NULL
);

-- Operaciones rechazadas (insuficiencia, conflicto de idempotencia, crédito): evidencia de RF2.5.
CREATE TABLE pedidos.intento_rechazado (
    id          BIGSERIAL    PRIMARY KEY,
    operacion   VARCHAR(40)  NOT NULL,
    canal       VARCHAR(12),
    cliente_id  BIGINT,
    pedido_id   BIGINT,
    usuario     VARCHAR(80),
    motivo      VARCHAR(40)  NOT NULL,
    detalle     JSONB,
    instancia   VARCHAR(30),
    creado_en   TIMESTAMPTZ  NOT NULL DEFAULT clock_timestamp()
);
CREATE INDEX ix_intento_rechazado ON pedidos.intento_rechazado (creado_en DESC);

CREATE TABLE pedidos.outbox_evento (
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
CREATE INDEX ix_pedidos_outbox_pend ON pedidos.outbox_evento (creado_en) WHERE estado = 'PENDIENTE';
CREATE INDEX ix_pedidos_outbox_agr  ON pedidos.outbox_evento (agregado_id);
