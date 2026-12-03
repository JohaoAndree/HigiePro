-- HigiePro · V5: Módulo 4 — E-commerce (4.4 Decisión 3). Datos propios mínimos.
-- Modelo de lectura del catálogo web (no es la fuente oficial de precio ni de stock).
CREATE TABLE ecommerce.producto_publicado (
    sku                VARCHAR(30)   PRIMARY KEY,
    nombre             VARCHAR(150)  NOT NULL,
    descripcion        VARCHAR(500),
    categoria          VARCHAR(60)   NOT NULL,
    marca              VARCHAR(60),
    presentacion       VARCHAR(60)   NOT NULL,
    unidad             VARCHAR(20)   NOT NULL,
    icono              VARCHAR(16),
    precio_referencia  NUMERIC(10,2) NOT NULL,
    habilitado         BOOLEAN       NOT NULL DEFAULT true,
    actualizado_por    VARCHAR(80)   NOT NULL DEFAULT 'sistema',
    actualizado_en     TIMESTAMPTZ   NOT NULL DEFAULT clock_timestamp()
);
CREATE INDEX ix_publicado_nombre_trgm ON ecommerce.producto_publicado USING gin (nombre gin_trgm_ops);
CREATE INDEX ix_publicado_categoria   ON ecommerce.producto_publicado (categoria) WHERE habilitado;

-- Carrito persistente del cliente autenticado (RF4.6, RF4.7, T-ECO-09).
CREATE TABLE ecommerce.carrito (
    id              BIGSERIAL   PRIMARY KEY,
    cliente_id      BIGINT      NOT NULL UNIQUE,
    creado_en       TIMESTAMPTZ NOT NULL DEFAULT clock_timestamp(),
    actualizado_en  TIMESTAMPTZ NOT NULL DEFAULT clock_timestamp()
);

CREATE TABLE ecommerce.item_carrito (
    id              BIGSERIAL     PRIMARY KEY,
    carrito_id      BIGINT        REFERENCES ecommerce.carrito (id),
    cliente_id      BIGINT        NOT NULL,
    sku             VARCHAR(30)   NOT NULL,
    cantidad        INT           NOT NULL CHECK (cantidad > 0),
    precio_visto    NUMERIC(10,2) NOT NULL,
    agregado_en     TIMESTAMPTZ   NOT NULL DEFAULT clock_timestamp(),
    actualizado_en  TIMESTAMPTZ   NOT NULL DEFAULT clock_timestamp(),
    CONSTRAINT uq_carrito_cliente_sku UNIQUE (cliente_id, sku)
);
CREATE INDEX ix_item_carrito_carrito ON ecommerce.item_carrito (carrito_id);

-- Evidencia de ESCC-07: cada intento de checkout revalida precio y disponibilidad antes de pagar.
CREATE TABLE ecommerce.revalidacion_checkout (
    id               BIGSERIAL    PRIMARY KEY,
    cliente_id       BIGINT       NOT NULL,
    clave_operacion  VARCHAR(80),
    resultado        VARCHAR(30)  NOT NULL,
    detalle          JSONB,
    pedido_id        BIGINT,
    instancia        VARCHAR(30),
    creado_en        TIMESTAMPTZ  NOT NULL DEFAULT clock_timestamp()
);
CREATE INDEX ix_revalidacion_cliente ON ecommerce.revalidacion_checkout (cliente_id, creado_en DESC);
