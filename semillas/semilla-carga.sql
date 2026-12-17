-- HigiePro · SEMILLA DE CARGA reproducible. Todos los datos son FICTICIOS y DETERMINISTAS (no usa random()):
-- dos aplicaciones sobre una base recién creada producen exactamente las mismas filas.
--
-- Uso (desde la raíz del repositorio):   .\demo.ps1 semilla-carga      (también la aplica .\demo.ps1 carga si falta)
-- Idempotente: si ya fue aplicada (existe el cliente CARGA-C00001) no modifica nada.
--
-- Volumen: 2 000 productos (4 000 filas de stock), 5 000 clientes, 20 000 pedidos (40 000 líneas), 3 000 casos,
--          con las proyecciones del CRM (ficha del cliente) y los hechos del dashboard coherentes con ellos.
-- Identificación: códigos con prefijo CARGA-, ids desde 1 000 001 (fuera del rango de las secuencias de la operación),
--                 categoría «Surtido mayorista (carga)» y usuario «semilla-carga».
-- Límites de negocio respetados:
--   · el stock físico de cada SKU CARGA-n coincide con el del inventario legado simulado: 40 + (n·37 mod 160);
--   · los pedidos de carga quedan ENTREGADO o CANCELADO, sin reservas activas (no alteran la disponibilidad);
--   · los casos de carga son CONSULTAS abiertas (REGISTRADO o EN_EVALUACION), sin cierres sin respuesta;
--   · no se insertan filas en los historiales de solo adición: la semilla no simula transiciones.
\set ON_ERROR_STOP on
SELECT EXISTS (SELECT 1 FROM crm.cliente WHERE codigo = 'CARGA-C00001') AS ya_aplicada \gset
\if :ya_aplicada
\echo 'Semilla de carga ya aplicada: no se modifica nada.'
\else
BEGIN;

-- ------------------------------------------------------------ Productos (maestro, publicación y stock)
INSERT INTO integracion.producto (sku, nombre, descripcion, categoria, marca, presentacion, unidad, icono, precio_vigente, precio_actualizado_por, fuente)
SELECT 'CARGA-' || lpad(n::text, 5, '0'),
       (ARRAY['Detergente','Desinfectante','Limpiador','Jabón','Ambientador','Cera','Desengrasante','Lejía','Toallas','Bolsas'])[1 + n % 10]
         || ' surtido ' || lpad(n::text, 5, '0'),
       'Producto FICTICIO de la semilla de carga reproducible',
       'Surtido mayorista (carga)', 'Línea Carga',
       (ARRAY['Galón 3.8 L','Bidón 5 L','Caja x 12','Paquete x 50'])[1 + n % 4],
       (ARRAY['galón','bidón','caja','paquete'])[1 + n % 4],
       '📦', 10.90 + (n % 90), 'semilla-carga', 'SEMILLA_CARGA'
FROM generate_series(1, 2000) AS n;

INSERT INTO ecommerce.producto_publicado (sku, nombre, descripcion, categoria, marca, presentacion, unidad, icono, precio_referencia, habilitado, actualizado_por)
SELECT sku, nombre, descripcion, categoria, marca, presentacion, unidad, icono, precio_vigente, true, 'semilla-carga'
FROM integracion.producto WHERE sku LIKE 'CARGA-%';

INSERT INTO pedidos.stock_producto (sku, sede, fisico, reservado, fisico_reportado, sincronizado_en, fuente)
SELECT 'CARGA-' || lpad(n::text, 5, '0'), s.sede, 40 + ((n * 37) % 160), 0, 40 + ((n * 37) % 160), now(), 'SEMILLA_CARGA'
FROM generate_series(1, 2000) AS n CROSS JOIN (VALUES ('LIMA'), ('AREQUIPA')) AS s(sede);

-- ------------------------------------------------------------ Clientes (2 de cada 3 B2B con RUC; 1 de cada 3 B2C con DNI)
INSERT INTO crm.cliente (id, codigo, tipo_cliente, tipo_documento, numero_documento, razon_social, nombre_comercial, telefono, correo,
                         direccion, ciudad, estado, creado_en, creado_por, actualizado_en, actualizado_por)
SELECT 1000000 + n,
       'CARGA-C' || lpad(n::text, 5, '0'),
       CASE WHEN n % 3 = 0 THEN 'B2C' ELSE 'B2B' END,
       CASE WHEN n % 3 = 0 THEN 'DNI' ELSE 'RUC' END,
       CASE WHEN n % 3 = 0 THEN lpad((60000000 + n)::text, 8, '0') ELSE '20' || lpad((800000000 + n)::text, 9, '0') END,
       CASE WHEN n % 3 = 0 THEN 'Persona de carga ' || lpad(n::text, 5, '0')
            ELSE (ARRAY['Comercializadora','Distribuidora','Servicios','Inversiones','Corporación'])[1 + n % 5] || ' de carga ' || lpad(n::text, 5, '0') || ' S.A.C.' END,
       NULL,
       '+51 900 9' || lpad((n % 100)::text, 2, '0') || ' ' || lpad((n % 1000)::text, 3, '0'),
       'carga' || n || '@carga.example',
       'Av. Carga ' || n || CASE WHEN n % 4 = 0 THEN ', Arequipa' ELSE ', Lima' END,
       CASE WHEN n % 4 = 0 THEN 'AREQUIPA' ELSE 'LIMA' END,
       CASE WHEN n % 50 = 0 THEN 'INACTIVO' ELSE 'ACTIVO' END,
       timestamptz '2026-01-01 09:00-05' + make_interval(days => n % 330),
       'semilla-carga',
       timestamptz '2026-01-01 09:00-05' + make_interval(days => n % 330),
       'semilla-carga'
FROM generate_series(1, 5000) AS n;

INSERT INTO dashboard.hecho_cliente (evento_id, cliente_id, tipo_cliente, ciudad, registrado_en)
SELECT md5('carga-cliente-' || id)::uuid, id, tipo_cliente, ciudad, creado_en FROM crm.cliente WHERE codigo LIKE 'CARGA-C%';

-- ------------------------------------------------------------ Pedidos (4 por cliente; 2 líneas distintas por pedido)
CREATE TEMP TABLE carga_pedido ON COMMIT DROP AS
SELECT k,
       1000000 + k AS id,
       'CARGA-P' || lpad(k::text, 6, '0') AS codigo,
       1000001 + ((k * 7) % 5000) AS cliente_id,
       timestamptz '2026-01-01 08:00-05' + make_interval(days => (k * 13) % 334, mins => (k * 17) % 600) AS creado_en,
       CASE WHEN k % 10 = 8 THEN 'CANCELADO' ELSE 'ENTREGADO' END AS estado,
       'CARGA-' || lpad((1 + k % 2000)::text, 5, '0') AS sku1, 1 + k % 5 AS cant1,
       -- (3k+1) mod 2000 nunca coincide con k mod 2000 (2k+1 es impar): las dos líneas siempre son SKU distintos.
       'CARGA-' || lpad((1 + (k * 3 + 1) % 2000)::text, 5, '0') AS sku2, 1 + (k * 3) % 4 AS cant2
FROM generate_series(1, 20000) AS k;

INSERT INTO pedidos.pedido (id, codigo, cliente_id, cliente_nombre, tipo_cliente, canal, sede, estado, total, descuento_pct, observacion,
                            stock_verificado, creado_en, creado_por, confirmado_en, actualizado_en, actualizado_por)
SELECT p.id, p.codigo, p.cliente_id, c.razon_social, c.tipo_cliente,
       CASE WHEN c.tipo_cliente = 'B2C' THEN 'ECOMMERCE' ELSE 'B2B' END, c.ciudad, p.estado,
       round(p1.precio_vigente * p.cant1 + p2.precio_vigente * p.cant2, 2), 0, 'Pedido de la semilla de carga', true,
       p.creado_en, 'semilla-carga',
       CASE WHEN p.estado = 'CANCELADO' THEN NULL ELSE p.creado_en + interval '2 minutes' END,
       p.creado_en + interval '2 days', 'semilla-carga'
FROM carga_pedido p
JOIN crm.cliente c ON c.id = p.cliente_id
JOIN integracion.producto p1 ON p1.sku = p.sku1
JOIN integracion.producto p2 ON p2.sku = p.sku2;

INSERT INTO pedidos.detalle_pedido (pedido_id, sku, descripcion, unidad, cantidad, precio_lista, precio_unitario, subtotal)
SELECT p.id, x.sku, pr.nombre || ' · ' || pr.presentacion, pr.unidad, x.cant, pr.precio_vigente, pr.precio_vigente, pr.precio_vigente * x.cant
FROM carga_pedido p
CROSS JOIN LATERAL (VALUES (p.sku1, p.cant1), (p.sku2, p.cant2)) AS x(sku, cant)
JOIN integracion.producto pr ON pr.sku = x.sku;

-- Proyección en el CRM (lo que el worker escribiría al procesar los eventos de cada pedido).
INSERT INTO crm.pedido_cliente (pedido_id, cliente_id, codigo_pedido, canal, sede, total, estado, fecha_pedido, fecha_evento, ultimo_evento_id,
                                evento_creado_en, asociado_en, actualizado_en)
SELECT id, cliente_id, codigo, canal, sede, total, estado, creado_en, actualizado_en, md5('carga-pedido-' || id)::uuid,
       actualizado_en, actualizado_en, actualizado_en
FROM pedidos.pedido WHERE codigo LIKE 'CARGA-P%';

-- Hechos del dashboard.
INSERT INTO dashboard.hechos_pedidos (pedido_id, codigo_pedido, cliente_id, canal, sede, estado, monto, creado_en, fecha_evento, ultimo_evento_id)
SELECT id, codigo, cliente_id, canal, sede, estado, total, creado_en, actualizado_en, md5('carga-pedido-' || id)::uuid
FROM pedidos.pedido WHERE codigo LIKE 'CARGA-P%';

INSERT INTO dashboard.hechos_ventas (evento_id, pedido_id, codigo_pedido, cliente_id, tipo_cliente, canal, sede, monto, unidades, confirmado_en, anulado_en)
SELECT md5('carga-venta-' || p.id)::uuid, p.id, p.codigo, p.cliente_id, p.tipo_cliente, p.canal, p.sede, p.total,
       (SELECT sum(d.cantidad)::int FROM pedidos.detalle_pedido d WHERE d.pedido_id = p.id), p.confirmado_en, NULL
FROM pedidos.pedido p WHERE p.codigo LIKE 'CARGA-P%' AND p.estado = 'ENTREGADO';

-- ------------------------------------------------------------ Casos de atención (consultas abiertas)
INSERT INTO atencion.caso_atencion (id, codigo_caso, tipo_caso, cliente_id, cliente_nombre, pedido_id, pedido_codigo, canal_origen, motivo_codigo,
                                    motivo_descripcion, descripcion, estado, prioridad, responsable, registrado_por, fecha_registro, actualizado_en)
SELECT 1000000 + j, 'CARGA-K' || lpad(j::text, 6, '0'), 'CONSULTA', c.id, c.razon_social, NULL, NULL,
       (ARRAY['WEB','BACKOFFICE','TELEFONO'])[1 + j % 3],
       m.codigo, m.descripcion, 'Consulta de la semilla de carga N.° ' || j,
       CASE WHEN j % 2 = 0 THEN 'REGISTRADO' ELSE 'EN_EVALUACION' END,
       (ARRAY['ALTA','MEDIA','BAJA'])[1 + j % 3],
       CASE WHEN j % 2 = 0 THEN NULL ELSE 'atencion.lima' END,
       'semilla-carga',
       timestamptz '2026-01-05 10:00-05' + make_interval(days => (j * 11) % 330),
       timestamptz '2026-01-05 10:00-05' + make_interval(days => (j * 11) % 330, hours => 1)
FROM generate_series(1, 3000) AS j
JOIN crm.cliente c ON c.id = 1000001 + ((j * 11) % 5000)
JOIN atencion.catalogo_motivo m ON m.tipo_caso = 'CONSULTA' AND m.codigo = (ARRAY['FICHA_TECNICA','PRECIOS','DISPONIBILIDAD'])[1 + j % 3];

INSERT INTO crm.caso_cliente (caso_id, cliente_id, codigo_caso, codigo_libro, tipo_caso, estado, pedido_codigo, motivo, fecha_registro, fecha_evento, ultimo_evento_id)
SELECT id, cliente_id, codigo_caso, NULL, tipo_caso, estado, NULL, motivo_descripcion, fecha_registro, actualizado_en, md5('carga-caso-' || id)::uuid
FROM atencion.caso_atencion WHERE codigo_caso LIKE 'CARGA-K%';

INSERT INTO dashboard.hechos_casos (caso_id, codigo_caso, cliente_id, tipo, motivo, estado, registrado_en, cerrado_en, fecha_evento, ultimo_evento_id)
SELECT id, codigo_caso, cliente_id, tipo_caso, motivo_codigo, estado, fecha_registro, NULL, actualizado_en, md5('carga-caso-' || id)::uuid
FROM atencion.caso_atencion WHERE codigo_caso LIKE 'CARGA-K%';

COMMIT;

ANALYZE integracion.producto; ANALYZE ecommerce.producto_publicado; ANALYZE pedidos.stock_producto; ANALYZE crm.cliente;
ANALYZE pedidos.pedido; ANALYZE pedidos.detalle_pedido; ANALYZE crm.pedido_cliente; ANALYZE atencion.caso_atencion; ANALYZE crm.caso_cliente;
ANALYZE dashboard.hechos_pedidos; ANALYZE dashboard.hechos_ventas; ANALYZE dashboard.hechos_casos; ANALYZE dashboard.hecho_cliente;
\echo 'Semilla de carga aplicada.'
\endif

SELECT (SELECT count(*) FROM integracion.producto WHERE sku LIKE 'CARGA-%')        AS productos_carga,
       (SELECT count(*) FROM crm.cliente WHERE codigo LIKE 'CARGA-C%')             AS clientes_carga,
       (SELECT count(*) FROM pedidos.pedido WHERE codigo LIKE 'CARGA-P%')          AS pedidos_carga,
       (SELECT count(*) FROM pedidos.detalle_pedido WHERE pedido_id > 1000000)     AS lineas_carga,
       (SELECT count(*) FROM atencion.caso_atencion WHERE codigo_caso LIKE 'CARGA-K%') AS casos_carga,
       (SELECT count(*) FROM dashboard.hechos_ventas WHERE codigo_pedido LIKE 'CARGA-P%') AS ventas_carga;
