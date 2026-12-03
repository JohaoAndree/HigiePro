-- HigiePro · V7: Módulo 5B — Dashboard con tablas de hechos alimentadas por eventos (4.5 Decisión 3).
CREATE TABLE dashboard.hechos_ventas (
    evento_id      UUID          PRIMARY KEY,
    pedido_id      BIGINT        NOT NULL UNIQUE,
    codigo_pedido  VARCHAR(20)   NOT NULL,
    cliente_id     BIGINT        NOT NULL,
    tipo_cliente   VARCHAR(3)    NOT NULL,
    canal          VARCHAR(12)   NOT NULL,
    sede           VARCHAR(10)   NOT NULL,
    monto          NUMERIC(12,2) NOT NULL,
    unidades       INT           NOT NULL,
    confirmado_en  TIMESTAMPTZ   NOT NULL,
    anulado_en     TIMESTAMPTZ,
    registrado_en  TIMESTAMPTZ   NOT NULL DEFAULT clock_timestamp()
);
CREATE INDEX ix_hechos_ventas_fecha ON dashboard.hechos_ventas (confirmado_en);

CREATE TABLE dashboard.hechos_pedidos (
    pedido_id        BIGINT        PRIMARY KEY,
    codigo_pedido    VARCHAR(20)   NOT NULL,
    cliente_id       BIGINT        NOT NULL,
    canal            VARCHAR(12)   NOT NULL,
    sede             VARCHAR(10)   NOT NULL,
    estado           VARCHAR(25)   NOT NULL,
    monto            NUMERIC(12,2) NOT NULL,
    creado_en        TIMESTAMPTZ   NOT NULL,
    fecha_evento     TIMESTAMPTZ   NOT NULL,
    ultimo_evento_id UUID          NOT NULL,
    actualizado_en   TIMESTAMPTZ   NOT NULL DEFAULT clock_timestamp()
);
CREATE INDEX ix_hechos_pedidos_fecha ON dashboard.hechos_pedidos (creado_en);

CREATE TABLE dashboard.hechos_casos (
    caso_id          BIGINT       PRIMARY KEY,
    codigo_caso      VARCHAR(20)  NOT NULL,
    cliente_id       BIGINT       NOT NULL,
    tipo             VARCHAR(15)  NOT NULL,
    motivo           VARCHAR(40),
    estado           VARCHAR(15)  NOT NULL,
    registrado_en    TIMESTAMPTZ  NOT NULL,
    cerrado_en       TIMESTAMPTZ,
    fecha_evento     TIMESTAMPTZ  NOT NULL,
    ultimo_evento_id UUID         NOT NULL,
    actualizado_en   TIMESTAMPTZ  NOT NULL DEFAULT clock_timestamp()
);
CREATE INDEX ix_hechos_casos_fecha ON dashboard.hechos_casos (registrado_en);

CREATE TABLE dashboard.hecho_cliente (
    evento_id      UUID         PRIMARY KEY,
    cliente_id     BIGINT       NOT NULL UNIQUE,
    tipo_cliente   VARCHAR(3)   NOT NULL,
    ciudad         VARCHAR(10)  NOT NULL,
    registrado_en  TIMESTAMPTZ  NOT NULL
);

-- Indicadores definidos por configuración sobre tablas agregadas (ESC-ND-09).
CREATE TABLE dashboard.definicion_indicador (
    codigo       VARCHAR(40)  PRIMARY KEY,
    nombre       VARCHAR(120) NOT NULL,
    descripcion  VARCHAR(300),
    fuente       VARCHAR(20)  NOT NULL CHECK (fuente IN ('hechos_ventas','hechos_pedidos','hechos_casos','hecho_cliente')),
    medida       VARCHAR(20)  NOT NULL CHECK (medida IN ('CONTAR','SUMAR_MONTO','SUMAR_UNIDADES','PROMEDIO_MONTO','CONTAR_CLIENTES')),
    filtros      JSONB        NOT NULL DEFAULT '[]'::jsonb,
    agrupar_por  VARCHAR(20),
    formato      VARCHAR(10)  NOT NULL DEFAULT 'numero' CHECK (formato IN ('numero','moneda')),
    visual       VARCHAR(10)  NOT NULL DEFAULT 'kpi' CHECK (visual IN ('kpi','barras','linea','torta')),
    roles        VARCHAR(200) NOT NULL DEFAULT 'GERENCIA_GENERAL,GERENCIA_COMERCIAL',
    orden        INT          NOT NULL DEFAULT 100,
    es_base      BOOLEAN      NOT NULL DEFAULT false,
    activo       BOOLEAN      NOT NULL DEFAULT true,
    creado_por   VARCHAR(80)  NOT NULL DEFAULT 'sistema',
    creado_en    TIMESTAMPTZ  NOT NULL DEFAULT clock_timestamp()
);

-- Estado de cada fuente de datos/proveedor para el aviso de fuente no disponible (ESC-ND-10).
CREATE TABLE dashboard.estado_fuente (
    fuente          VARCHAR(30)  PRIMARY KEY,
    descripcion     VARCHAR(150) NOT NULL,
    estado          VARCHAR(15)  NOT NULL CHECK (estado IN ('OK','DEGRADADO','NO_DISPONIBLE','DESCONOCIDO')),
    detalle         VARCHAR(300),
    ultimo_ok_en    TIMESTAMPTZ,
    ultimo_fallo_en TIMESTAMPTZ,
    detectado_en    TIMESTAMPTZ,
    actualizado_en  TIMESTAMPTZ  NOT NULL DEFAULT clock_timestamp()
);
INSERT INTO dashboard.estado_fuente (fuente, descripcion, estado) VALUES
    ('PROCESADOR_EVENTOS', 'Worker: bandeja de salida → CRM, notificaciones, dashboard y facturación', 'DESCONOCIDO'),
    ('INVENTARIO_LEGADO',  'Sistema de inventario (simulador local)', 'DESCONOCIDO'),
    ('MENSAJERIA',         'Proveedor de mensajería activo (simulador local)', 'DESCONOCIDO'),
    ('FACTURACION',        'Facturación electrónica homologada (simulador local)', 'DESCONOCIDO');

CREATE TABLE dashboard.evento_procesado (
    evento_id     UUID        NOT NULL,
    consumidor    VARCHAR(40) NOT NULL,
    procesado_en  TIMESTAMPTZ NOT NULL DEFAULT clock_timestamp(),
    PRIMARY KEY (evento_id, consumidor)
);
