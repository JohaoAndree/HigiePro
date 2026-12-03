-- HigiePro · V9: semilla PEQUEÑA y explicable (todos los datos son FICTICIOS).
-- Historia: HigiePro abastece a una clínica, un colegio y una tercerizadora en Lima, a un hotel y un
-- instituto en Arequipa, y a compradores B2C de su tienda web. Documentos (RUC/DNI), correos (*.example)
-- y teléfonos (+51 900 ...) son inventados. Ningún mensaje sale a destinatarios reales.

-- ------------------------------------------------------------ Productos (herramienta comercial simulada)
INSERT INTO integracion.producto (sku, nombre, descripcion, categoria, marca, presentacion, unidad, icono, precio_vigente) VALUES
('HIG-JAB-001','Jabón líquido antibacterial','Jabón para lavado de manos de uso institucional, pH neutro.','Jabones y geles','Línea Clínica','Bidón 5 L','bidón','🧴',45.00),
('HIG-JAB-002','Jabón líquido antiséptico','Jabón antiséptico para dispensadores de 1 L.','Jabones y geles','Línea Clínica','Frasco 1 L','frasco','🧼',24.50),
('HIG-GEL-003','Alcohol en gel 70°','Gel desinfectante de manos con glicerina.','Jabones y geles','Línea Clínica','Bidón 4 L','bidón','🧪',48.00),
('HIG-DES-004','Desinfectante amonio cuaternario 5.ª gen.','Desinfectante hospitalario de superficies, dilución 1:100.','Desinfección hospitalaria','Línea Clínica','Galón 3.8 L','galón','🏥',85.00),
('HIG-DES-005','Lejía concentrada 5 %','Hipoclorito de sodio para desinfección general.','Limpieza de superficies','Línea Institucional','Galón 3.8 L','galón','🫧',18.90),
('HIG-PAP-012','Papel toalla interfoliado doble hoja','Papel toalla para dispensador, 20 paquetes de 150 hojas.','Papelería institucional','Línea Institucional','Caja x 20 paquetes','caja','📦',92.00),
('HIG-PAP-013','Papel higiénico jumbo 250 m','Rollo jumbo para dispensador institucional.','Papelería institucional','Línea Institucional','Paca x 6 rollos','paca','🧻',54.00),
('HIG-LIM-020','Limpiador multiusos neutro','Limpiador de pisos y superficies con aroma suave.','Limpieza de superficies','Línea Institucional','Galón 3.8 L','galón','🧽',32.00),
('HIG-LIM-021','Desengrasante industrial','Desengrasante alcalino para cocinas industriales.','Limpieza de superficies','Línea Industrial','Galón 3.8 L','galón','🛢️',39.50),
('HIG-BOL-030','Bolsas de basura 140 L negras','Bolsas de alta resistencia para contenedores.','Accesorios de limpieza','Línea Institucional','Paquete x 50','paquete','🗑️',28.00),
('HIG-EQP-040','Dispensador de jabón 1 L','Dispensador de pared en ABS con visor.','Equipos y dispensadores','Línea Institucional','Unidad','unidad','🚰',65.00),
('HIG-GUA-050','Guantes de nitrilo talla M','Guantes descartables sin polvo.','Protección personal','Línea Clínica','Caja x 100','caja','🧤',35.00);

INSERT INTO ecommerce.producto_publicado (sku, nombre, descripcion, categoria, marca, presentacion, unidad, icono, precio_referencia, habilitado)
SELECT sku, nombre, descripcion, categoria, marca, presentacion, unidad, icono, precio_vigente, true FROM integracion.producto;

-- Copia local del stock físico (el dueño es el inventario legado; ver simuladores/datos/inventario-inicial.json).
INSERT INTO pedidos.stock_producto (sku, sede, fisico, reservado, fisico_reportado, sincronizado_en, fuente) VALUES
('HIG-JAB-001','LIMA',120,0,120,now(),'SEMILLA'), ('HIG-JAB-001','AREQUIPA',30,0,30,now(),'SEMILLA'),
('HIG-JAB-002','LIMA', 85,0, 85,now(),'SEMILLA'), ('HIG-JAB-002','AREQUIPA',25,0,25,now(),'SEMILLA'),
('HIG-GEL-003','LIMA', 54,12,54,now(),'SEMILLA'), ('HIG-GEL-003','AREQUIPA',18,0,18,now(),'SEMILLA'),
('HIG-DES-004','LIMA', 15,0, 15,now(),'SEMILLA'), ('HIG-DES-004','AREQUIPA',10,0,10,now(),'SEMILLA'),
('HIG-DES-005','LIMA',200,0,200,now(),'SEMILLA'), ('HIG-DES-005','AREQUIPA',60,0,60,now(),'SEMILLA'),
('HIG-PAP-012','LIMA', 45,0, 45,now(),'SEMILLA'), ('HIG-PAP-012','AREQUIPA',12,0,12,now(),'SEMILLA'),
('HIG-PAP-013','LIMA', 70,0, 70,now(),'SEMILLA'), ('HIG-PAP-013','AREQUIPA',20,0,20,now(),'SEMILLA'),
('HIG-LIM-020','LIMA', 60,0, 60,now(),'SEMILLA'), ('HIG-LIM-020','AREQUIPA',22,0,22,now(),'SEMILLA'),
('HIG-LIM-021','LIMA',  4,0,  4,now(),'SEMILLA'), ('HIG-LIM-021','AREQUIPA', 8,0, 8,now(),'SEMILLA'),
('HIG-BOL-030','LIMA',150,0,150,now(),'SEMILLA'), ('HIG-BOL-030','AREQUIPA',40,0,40,now(),'SEMILLA'),
('HIG-EQP-040','LIMA', 25,0, 25,now(),'SEMILLA'), ('HIG-EQP-040','AREQUIPA', 6,0, 6,now(),'SEMILLA'),
('HIG-GUA-050','LIMA', 80,0, 80,now(),'SEMILLA'), ('HIG-GUA-050','AREQUIPA',30,0,30,now(),'SEMILLA');

-- ------------------------------------------------------------ Clientes (CRM)
INSERT INTO crm.cliente (id, codigo, tipo_cliente, tipo_documento, numero_documento, razon_social, nombre_comercial, telefono, correo, direccion, ciudad, estado, creado_en, creado_por, actualizado_en, actualizado_por) VALUES
(1,'CLI-000001','B2B','RUC','20999000011','Clínica Vida Plena del Sur S.A.C.','Clínica Vida Plena','+51 900 100 001','compras@vidaplena.example','Av. Salud Demo 450, San Borja, Lima','LIMA','ACTIVO','2026-03-10 09:00-05','ejecutivo.lima','2026-03-10 09:00-05','ejecutivo.lima'),
(2,'CLI-000002','B2B','RUC','20999000029','Colegio Horizonte Andino S.A.C.','Colegio Horizonte Andino','+51 900 100 002','logistica@horizonteandino.example','Jr. Las Aulas 120, Santiago de Surco, Lima','LIMA','ACTIVO','2026-04-02 10:30-05','ejecutivo.lima','2026-04-02 10:30-05','ejecutivo.lima'),
(3,'CLI-000003','B2B','RUC','20999000037','Hotel Sillar Andino S.A.C.','Hotel Sillar Andino','+51 900 100 003','compras@sillarandino.example','Calle Volcán 233, Yanahuara, Arequipa','AREQUIPA','ACTIVO','2026-05-15 11:00-05','ejecutivo2.lima','2026-05-15 11:00-05','ejecutivo2.lima'),
(4,'CLI-000004','B2B','RUC','20999000045','Servicios Generales Brillo Total S.A.C.','Brillo Total','+51 900 100 004','operaciones@brillototal.example','Av. Industrial Demo 980, Ate, Lima','LIMA','ACTIVO','2026-06-20 15:45-05','ejecutivo.lima','2026-06-20 15:45-05','ejecutivo.lima'),
(5,'CLI-000005','B2B','RUC','20999000053','Instituto Técnico Volcán Blanco S.A.C.','Instituto Volcán Blanco','+51 900 100 005','abastecimiento@volcanblanco.example','Av. Educación 77, Cayma, Arequipa','AREQUIPA','ACTIVO','2026-11-08 12:10-05','ejecutivo2.lima','2026-11-08 12:10-05','ejecutivo2.lima'),
(6,'CLI-000006','B2C','DNI','70000001','Lucía Ramos Quispe',NULL,'+51 900 200 001','lucia.ramos@cliente.example','Calle Los Jazmines 145, Miraflores, Lima','LIMA','ACTIVO','2026-09-01 19:20-05','tienda-web','2026-09-01 19:20-05','tienda-web'),
(7,'CLI-000007','B2C','DNI','70000002','Jorge Huamán Torres',NULL,'+51 900 200 002','jorge.huaman@cliente.example','Av. Ejército 512, Cayma, Arequipa','AREQUIPA','ACTIVO','2026-10-12 08:40-05','tienda-web','2026-10-12 08:40-05','tienda-web'),
(8,'CLI-000008','B2C','DNI','70000003','Rosa Delgado Paredes',NULL,'+51 900 200 003','rosa.delgado@cliente.example','Jr. Huallaga 300, Cercado de Lima, Lima','LIMA','ACTIVO','2026-11-25 17:05-05','tienda-web','2026-11-25 17:05-05','tienda-web'),
(9,'CLI-000009','B2B','RUC','20999000061','Bodega Don Lucho E.I.R.L.','Bodega Don Lucho','+51 900 100 009','donlucho@bodega.example','Mercado Central puesto 12, Cercado de Lima, Lima','LIMA','INACTIVO','2026-02-14 09:15-05','ejecutivo2.lima','2026-08-30 10:00-05','supervisor.ventas');

INSERT INTO crm.historial_cliente (cliente_id, accion, detalle, version_resultante, usuario, canal, instancia, fecha_hora)
SELECT id, 'REGISTRO', jsonb_build_object('origen','SEMILLA','codigo',codigo), 0, creado_por, 'SEMILLA', 'semilla', creado_en FROM crm.cliente;
INSERT INTO crm.historial_cliente (cliente_id, accion, detalle, version_resultante, usuario, canal, instancia, fecha_hora)
VALUES (9, 'CAMBIO_ESTADO', '{"origen":"SEMILLA","estado":{"antes":"ACTIVO","despues":"INACTIVO"},"motivo":"Sin compras desde febrero"}', 0, 'supervisor.ventas', 'SEMILLA', 'semilla', '2026-08-30 10:00-05');

INSERT INTO crm.contacto_cliente (cliente_id, nombre, cargo, telefono, correo, es_principal, creado_por) VALUES
(1,'Dra. Mariana Vargas','Jefa de compras','+51 900 300 001','mvargas@vidaplena.example',true,'ejecutivo.lima'),
(1,'Carlos Ruiz','Responsable de almacén','+51 900 300 002','cruiz@vidaplena.example',false,'ejecutivo.lima'),
(2,'Prof. Andrés Salas','Administrador','+51 900 300 003','asalas@horizonteandino.example',true,'ejecutivo.lima'),
(3,'Silvia Chávez','Ama de llaves','+51 900 300 004','schavez@sillarandino.example',true,'ejecutivo2.lima'),
(4,'Raúl Medina','Jefe de operaciones','+51 900 300 005','rmedina@brillototal.example',true,'ejecutivo.lima'),
(5,'Lic. Teresa Apaza','Logística','+51 900 300 006','tapaza@volcanblanco.example',true,'ejecutivo2.lima');

INSERT INTO crm.condicion_comercial (cliente_id, lista_precio, descuento_pct, linea_credito, dias_credito, vigente_desde) VALUES
(1,'Distribuidor hospitalario',10.00,50000,30,'2026-01-01'),
(2,'Institucional educación',5.00,20000,30,'2026-01-01'),
(3,'Hotelería sur',7.00,25000,45,'2026-01-01'),
(4,'Tercerizadoras de limpieza',12.00,60000,30,'2026-01-01'),
(5,'Institucional educación',5.00,15000,30,'2026-11-08'),
(6,'Lista web B2C',0,0,0,'2026-01-01'),
(7,'Lista web B2C',0,0,0,'2026-01-01'),
(8,'Lista web B2C',0,0,0,'2026-01-01'),
(9,'Minorista',0,3000,15,'2026-01-01');

INSERT INTO crm.interaccion_cliente (cliente_id, tipo, descripcion, usuario, canal, fecha_hora) VALUES
(1,'REUNION','Reunión de renovación comercial con la Dra. Vargas: se mantiene 10 % de descuento por volumen en jabones y desinfectantes.','ejecutivo.lima','BACKOFFICE','2026-11-03 10:30-05'),
(1,'LLAMADA','Seguimiento de la entrega de PED-2026-000002: el cliente confirma recepción conforme.','ejecutivo2.lima','BACKOFFICE','2026-11-20 16:15-05'),
(3,'CORREO','Envío de cotización de limpiadores para la temporada alta de diciembre.','ejecutivo2.lima','BACKOFFICE','2026-11-14 09:10-05'),
(4,'VISITA','Visita a planta: evaluación de consumo mensual de desengrasante.','ejecutivo.lima','BACKOFFICE','2026-11-19 11:00-05');

INSERT INTO crm.segmento (codigo, nombre, descripcion, regla, creado_por, actualizado_por) VALUES
('B2B_ALTO_VALOR','B2B alto valor','Empresas con compras ≥ S/ 1,500 en los últimos 90 días',
 '{"condiciones":[{"campo":"tipo_cliente","op":"=","valor":"B2B"},{"campo":"monto_90d","op":">=","valor":1500}]}','gerente.comercial','gerente.comercial'),
('B2C_DIGITAL','B2C clientes digitales','Personas con al menos un pedido web en los últimos 90 días',
 '{"condiciones":[{"campo":"tipo_cliente","op":"=","valor":"B2C"},{"campo":"pedidos_web_90d","op":">=","valor":1}]}','gerente.comercial','gerente.comercial'),
('SEDE_AREQUIPA','Clientes activos de Arequipa','Clientes activos atendidos desde la operación de Arequipa',
 '{"condiciones":[{"campo":"ciudad","op":"=","valor":"AREQUIPA"},{"campo":"estado","op":"=","valor":"ACTIVO"}]}','gerente.comercial','gerente.comercial');

-- ------------------------------------------------------------ Pedidos históricos (noviembre 2026)
INSERT INTO pedidos.pedido (id, codigo, cliente_id, cliente_nombre, tipo_cliente, canal, sede, estado, total, descuento_pct, observacion, stock_verificado, creado_en, creado_por, confirmado_en, actualizado_en, actualizado_por) VALUES
(1,'PED-2026-000001',1,'Clínica Vida Plena del Sur S.A.C.','B2B','B2B','LIMA','ENTREGADO',980.10,10,'Reposición mensual',true,'2026-11-04 10:15-05','ejecutivo.lima','2026-11-04 10:16-05','2026-11-06 11:20-05','almacen.lima'),
(2,'PED-2026-000002',1,'Clínica Vida Plena del Sur S.A.C.','B2B','B2B','LIMA','ENTREGADO',1179.00,10,'Pedido para áreas críticas',true,'2026-11-18 09:30-05','ejecutivo.lima','2026-11-18 09:32-05','2026-11-20 10:05-05','almacen.lima'),
(3,'PED-2026-000003',1,'Clínica Vida Plena del Sur S.A.C.','B2B','B2B','LIMA','EN_PREPARACION',518.40,10,NULL,true,'2026-11-28 16:05-05','ejecutivo.lima','2026-11-28 16:06-05','2026-11-29 09:00-05','almacen.lima'),
(4,'PED-2026-000004',6,'Lucía Ramos Quispe','B2C','ECOMMERCE','LIMA','ENTREGADO',97.00,0,NULL,true,'2026-11-10 20:14-05','cliente-6','2026-11-10 20:16-05','2026-11-12 13:40-05','almacen.lima'),
(5,'PED-2026-000005',3,'Hotel Sillar Andino S.A.C.','B2B','B2B','AREQUIPA','ENTREGADO',498.48,7,NULL,true,'2026-11-15 11:00-05','ejecutivo2.lima','2026-11-15 11:02-05','2026-11-17 15:30-05','almacen.lima'),
(6,'PED-2026-000006',4,'Servicios Generales Brillo Total S.A.C.','B2B','B2B','LIMA','CANCELADO',208.56,12,'Cliente reprogramó su compra',false,'2026-11-20 12:00-05','ejecutivo.lima',NULL,'2026-11-20 17:45-05','ejecutivo.lima'),
(7,'PED-2026-000007',7,'Jorge Huamán Torres','B2C','ECOMMERCE','AREQUIPA','ENTREGADO',70.00,0,NULL,true,'2026-11-22 18:30-05','cliente-7','2026-11-22 18:31-05','2026-11-24 12:10-05','almacen.lima');
SELECT setval('pedidos.pedido_id_seq', 7);
SELECT setval('pedidos.pedido_codigo_seq', 7);

INSERT INTO pedidos.detalle_pedido (pedido_id, sku, descripcion, unidad, cantidad, precio_lista, precio_unitario, subtotal) VALUES
(1,'HIG-JAB-001','Jabón líquido antibacterial · Bidón 5 L','bidón',20,45.00,40.50,810.00),
(1,'HIG-DES-005','Lejía concentrada 5 % · Galón 3.8 L','galón',10,18.90,17.01,170.10),
(2,'HIG-DES-004','Desinfectante amonio cuaternario 5.ª gen. · Galón 3.8 L','galón',10,85.00,76.50,765.00),
(2,'HIG-PAP-012','Papel toalla interfoliado doble hoja · Caja x 20 paquetes','caja',5,92.00,82.80,414.00),
(3,'HIG-GEL-003','Alcohol en gel 70° · Bidón 4 L','bidón',12,48.00,43.20,518.40),
(4,'HIG-JAB-002','Jabón líquido antiséptico · Frasco 1 L','frasco',2,24.50,24.50,49.00),
(4,'HIG-GEL-003','Alcohol en gel 70° · Bidón 4 L','bidón',1,48.00,48.00,48.00),
(5,'HIG-LIM-020','Limpiador multiusos neutro · Galón 3.8 L','galón',8,32.00,29.76,238.08),
(5,'HIG-BOL-030','Bolsas de basura 140 L negras · Paquete x 50','paquete',10,28.00,26.04,260.40),
(6,'HIG-LIM-021','Desengrasante industrial · Galón 3.8 L','galón',6,39.50,34.76,208.56),
(7,'HIG-GUA-050','Guantes de nitrilo talla M · Caja x 100','caja',2,35.00,35.00,70.00);

INSERT INTO pedidos.reserva_stock (pedido_id, sku, sede, cantidad, estado, creada_en) VALUES
(3,'HIG-GEL-003','LIMA',12,'ACTIVA','2026-11-28 16:06-05');

INSERT INTO pedidos.historial_estado_pedido (pedido_id, estado_anterior, estado_nuevo, usuario, canal, motivo, instancia, fecha_hora) VALUES
(1,NULL,'PENDIENTE','ejecutivo.lima','B2B','Registro del pedido','semilla','2026-11-04 10:15-05'),
(1,'PENDIENTE','CONFIRMADO','ejecutivo.lima','B2B','Reserva aprobada','semilla','2026-11-04 10:16-05'),
(1,'CONFIRMADO','EN_PREPARACION','almacen.lima','BACKOFFICE',NULL,'semilla','2026-11-05 08:30-05'),
(1,'EN_PREPARACION','DESPACHADO','almacen.lima','BACKOFFICE','Guía de remisión T001-004512','semilla','2026-11-05 15:00-05'),
(1,'DESPACHADO','ENTREGADO','almacen.lima','BACKOFFICE','Conformidad firmada','semilla','2026-11-06 11:20-05'),
(2,NULL,'PENDIENTE','ejecutivo.lima','B2B','Registro del pedido','semilla','2026-11-18 09:30-05'),
(2,'PENDIENTE','CONFIRMADO','ejecutivo.lima','B2B','Reserva aprobada','semilla','2026-11-18 09:32-05'),
(2,'CONFIRMADO','EN_PREPARACION','almacen.lima','BACKOFFICE',NULL,'semilla','2026-11-19 08:15-05'),
(2,'EN_PREPARACION','DESPACHADO','almacen.lima','BACKOFFICE','Guía de remisión T001-004601','semilla','2026-11-19 14:40-05'),
(2,'DESPACHADO','ENTREGADO','almacen.lima','BACKOFFICE','Conformidad firmada','semilla','2026-11-20 10:05-05'),
(3,NULL,'PENDIENTE','ejecutivo.lima','B2B','Registro del pedido','semilla','2026-11-28 16:05-05'),
(3,'PENDIENTE','CONFIRMADO','ejecutivo.lima','B2B','Reserva aprobada','semilla','2026-11-28 16:06-05'),
(3,'CONFIRMADO','EN_PREPARACION','almacen.lima','BACKOFFICE',NULL,'semilla','2026-11-29 09:00-05'),
(4,NULL,'PENDIENTE','cliente-6','ECOMMERCE','Registro del pedido web','semilla','2026-11-10 20:14-05'),
(4,'PENDIENTE','PENDIENTE_PAGO','cliente-6','ECOMMERCE','Reserva temporal de 30 min','semilla','2026-11-10 20:14-05'),
(4,'PENDIENTE_PAGO','CONFIRMADO','pasarela','INTEGRACION','Pago aprobado por la pasarela (ficticia)','semilla','2026-11-10 20:16-05'),
(4,'CONFIRMADO','EN_PREPARACION','almacen.lima','BACKOFFICE',NULL,'semilla','2026-11-11 09:00-05'),
(4,'EN_PREPARACION','DESPACHADO','almacen.lima','BACKOFFICE',NULL,'semilla','2026-11-11 16:00-05'),
(4,'DESPACHADO','ENTREGADO','almacen.lima','BACKOFFICE',NULL,'semilla','2026-11-12 13:40-05'),
(5,NULL,'PENDIENTE','ejecutivo2.lima','B2B','Registro del pedido','semilla','2026-11-15 11:00-05'),
(5,'PENDIENTE','CONFIRMADO','ejecutivo2.lima','B2B','Reserva aprobada','semilla','2026-11-15 11:02-05'),
(5,'CONFIRMADO','EN_PREPARACION','almacen.lima','BACKOFFICE',NULL,'semilla','2026-11-16 08:00-05'),
(5,'EN_PREPARACION','DESPACHADO','almacen.lima','BACKOFFICE',NULL,'semilla','2026-11-16 17:00-05'),
(5,'DESPACHADO','ENTREGADO','almacen.lima','BACKOFFICE','Entrega parcial reportada por el cliente','semilla','2026-11-17 15:30-05'),
(6,NULL,'PENDIENTE','ejecutivo.lima','B2B','Registro del pedido','semilla','2026-11-20 12:00-05'),
(6,'PENDIENTE','CANCELADO','ejecutivo.lima','B2B','Cliente reprogramó su compra','semilla','2026-11-20 17:45-05'),
(7,NULL,'PENDIENTE','cliente-7','ECOMMERCE','Registro del pedido web','semilla','2026-11-22 18:30-05'),
(7,'PENDIENTE','PENDIENTE_PAGO','cliente-7','ECOMMERCE','Reserva temporal de 30 min','semilla','2026-11-22 18:30-05'),
(7,'PENDIENTE_PAGO','CONFIRMADO','pasarela','INTEGRACION','Pago aprobado por la pasarela (ficticia)','semilla','2026-11-22 18:31-05'),
(7,'CONFIRMADO','EN_PREPARACION','almacen.lima','BACKOFFICE',NULL,'semilla','2026-11-23 09:00-05'),
(7,'EN_PREPARACION','DESPACHADO','almacen.lima','BACKOFFICE',NULL,'semilla','2026-11-23 15:00-05'),
(7,'DESPACHADO','ENTREGADO','almacen.lima','BACKOFFICE',NULL,'semilla','2026-11-24 12:10-05');

-- Eventos históricos en la bandeja de salida (el worker construye proyecciones CRM y hechos del dashboard).
INSERT INTO pedidos.outbox_evento (id, tipo_evento, version_payload, agregado_tipo, agregado_id, payload, usuario, instancia)
SELECT gen_random_uuid(), 'PedidoRegistrado', 1, 'PEDIDO', p.id::text,
       jsonb_build_object('pedidoId',p.id,'codigo',p.codigo,'clienteId',p.cliente_id,'clienteNombre',p.cliente_nombre,
                          'correo',cl.correo,'tipoCliente',p.tipo_cliente,'canal',p.canal,'sede',p.sede,'total',p.total,'estado','PENDIENTE',
                          'fechaPedido',p.creado_en,'fechaEvento',p.creado_en,'usuario',p.creado_por,'origen','SEMILLA'),
       p.creado_por, 'semilla'
FROM pedidos.pedido p
JOIN crm.cliente cl ON cl.id = p.cliente_id
ORDER BY p.id;

INSERT INTO pedidos.outbox_evento (id, tipo_evento, version_payload, agregado_tipo, agregado_id, payload, usuario, instancia)
SELECT gen_random_uuid(), 'PedidoConfirmado', 1, 'PEDIDO', p.id::text,
       jsonb_build_object('pedidoId',p.id,'codigo',p.codigo,'clienteId',p.cliente_id,'clienteNombre',p.cliente_nombre,
                          'correo',cl.correo,'tipoCliente',p.tipo_cliente,'canal',p.canal,'sede',p.sede,'total',p.total,'estado','CONFIRMADO',
                          'unidades',(SELECT sum(d.cantidad) FROM pedidos.detalle_pedido d WHERE d.pedido_id = p.id),
                          'fechaPedido',p.creado_en,'fechaConfirmacion',p.confirmado_en,'fechaEvento',p.confirmado_en,
                          'usuario',p.creado_por,'origen','SEMILLA'),
       p.creado_por, 'semilla'
FROM pedidos.pedido p
JOIN crm.cliente cl ON cl.id = p.cliente_id
WHERE p.confirmado_en IS NOT NULL ORDER BY p.id;

INSERT INTO pedidos.outbox_evento (id, tipo_evento, version_payload, agregado_tipo, agregado_id, payload, usuario, instancia)
SELECT gen_random_uuid(), 'PedidoEstadoCambiado', 1, 'PEDIDO', p.id::text,
       jsonb_build_object('pedidoId',p.id,'codigo',p.codigo,'clienteId',p.cliente_id,'clienteNombre',p.cliente_nombre,
                          'correo',cl.correo,'tipoCliente',p.tipo_cliente,'canal',p.canal,'sede',p.sede,'total',p.total,
                          'estadoAnterior',h.estado_anterior,'estadoNuevo',p.estado,'motivo',h.motivo,
                          'fechaPedido',p.creado_en,'fechaEvento',h.fecha_hora,'usuario',h.usuario,'origen','SEMILLA'),
       h.usuario, 'semilla'
FROM pedidos.pedido p
JOIN crm.cliente cl ON cl.id = p.cliente_id
JOIN LATERAL (SELECT * FROM pedidos.historial_estado_pedido x WHERE x.pedido_id = p.id ORDER BY x.fecha_hora DESC, x.id DESC LIMIT 1) h ON true
WHERE p.estado <> 'CONFIRMADO' ORDER BY p.id;

-- ------------------------------------------------------------ Atención al cliente
INSERT INTO atencion.catalogo_motivo (tipo_caso, codigo, descripcion) VALUES
('CONSULTA','FICHA_TECNICA','Ficha técnica o modo de uso'),
('CONSULTA','PRECIOS','Precios y condiciones comerciales'),
('CONSULTA','DISPONIBILIDAD','Disponibilidad de productos'),
('RECLAMO','ENTREGA_INCOMPLETA','Entrega incompleta'),
('RECLAMO','PRODUCTO_DEFECTUOSO','Producto defectuoso'),
('RECLAMO','COBRO_INCORRECTO','Cobro incorrecto'),
('RECLAMO','ATENCION_INADECUADA','Atención inadecuada'),
('INCIDENCIA','RETRASO_TRANSPORTE','Retraso en el transporte'),
('INCIDENCIA','ENVASE_DANADO','Envase dañado en la entrega'),
('INCIDENCIA','DIRECCION_ERRADA','Dirección de entrega errada'),
('DEVOLUCION','ENVASE_DANADO','Envase dañado'),
('DEVOLUCION','PRODUCTO_EQUIVOCADO','Producto equivocado'),
('DEVOLUCION','NO_CONFORME','Producto no conforme');

INSERT INTO atencion.caso_atencion (id, codigo_caso, tipo_caso, cliente_id, cliente_nombre, pedido_id, pedido_codigo, canal_origen, motivo_codigo, motivo_descripcion, descripcion, estado, prioridad, responsable, registrado_por, fecha_registro, actualizado_en, cerrado_en, cerrado_por, resultado_cierre) VALUES
(1,'CON-2026-000001','CONSULTA',1,'Clínica Vida Plena del Sur S.A.C.',NULL,NULL,'TELEFONO','FICHA_TECNICA','Ficha técnica o modo de uso','Consulta sobre la dilución recomendada del desinfectante HIG-DES-004 para quirófanos.','CERRADO','MEDIA','atencion.lima','atencion.lima','2026-11-05 10:00-05','2026-11-06 09:00-05','2026-11-06 09:00-05','supervisor.postventa','Consulta absuelta'),
(2,'REC-2026-000002','RECLAMO',3,'Hotel Sillar Andino S.A.C.',5,'PED-2026-000005','TELEFONO','ENTREGA_INCOMPLETA','Entrega incompleta','Faltaron 2 paquetes de bolsas de 140 L en la entrega de PED-2026-000005.','EN_EVALUACION','ALTA','atencion2.lima','atencion.lima','2026-11-17 18:00-05','2026-11-18 09:00-05',NULL,NULL,NULL),
(3,'INC-2026-000003','INCIDENCIA',6,'Lucía Ramos Quispe',4,'PED-2026-000004','WEB','ENVASE_DANADO','Envase dañado en la entrega','Un frasco de jabón llegó con la tapa rota.','CON_RESPUESTA','MEDIA','atencion.lima','atencion.lima','2026-11-12 18:20-05','2026-11-13 10:30-05',NULL,NULL,NULL);
SELECT setval('atencion.caso_id_seq', 3);
SELECT setval('atencion.caso_codigo_seq', 3);

INSERT INTO atencion.reclamo_libro (caso_id, periodo_anual, correlativo_anual, codigo, tipo_registro, detalle_disconformidad, pedido_consumidor, monto_reclamado, creado_en)
VALUES (2, 2026, 1, 'LR-2026-000001', 'RECLAMO', 'Faltaron 2 paquetes de bolsas de 140 L en la entrega de PED-2026-000005.', 'Reposición de los 2 paquetes faltantes', 52.08, '2026-11-17 18:00-05');
SELECT setval('atencion.reclamo_libro_correlativo_seq', 1);

INSERT INTO atencion.respuesta_caso (caso_id, descripcion_solucion, usuario, fecha_hora) VALUES
(1,'Se remitió la ficha técnica y la hoja de seguridad; dilución 1:100 para superficies críticas.','atencion.lima','2026-11-05 11:00-05'),
(3,'Se coordinó el cambio del frasco dañado en la próxima entrega, sin costo para la clienta.','atencion.lima','2026-11-13 10:30-05');

INSERT INTO atencion.bitacora_reclamo (caso_id, estado_anterior, estado_nuevo, observacion, responsable, usuario, canal, instancia, fecha_hora) VALUES
(1,NULL,'REGISTRADO','Registro de consulta telefónica',NULL,'atencion.lima','BACKOFFICE','semilla','2026-11-05 10:00-05'),
(1,'REGISTRADO','EN_EVALUACION','Asignado','atencion.lima','atencion.lima','BACKOFFICE','semilla','2026-11-05 10:05-05'),
(1,'EN_EVALUACION','CON_RESPUESTA','Respuesta registrada','atencion.lima','atencion.lima','BACKOFFICE','semilla','2026-11-05 11:00-05'),
(1,'CON_RESPUESTA','CERRADO','Consulta absuelta','atencion.lima','supervisor.postventa','BACKOFFICE','semilla','2026-11-06 09:00-05'),
(2,NULL,'REGISTRADO','Reclamo telefónico registrado en el Libro LR-2026-000001',NULL,'atencion.lima','BACKOFFICE','semilla','2026-11-17 18:00-05'),
(2,'REGISTRADO','EN_EVALUACION','Asignado a especialista','atencion2.lima','supervisor.postventa','BACKOFFICE','semilla','2026-11-18 09:00-05'),
(3,NULL,'REGISTRADO','Incidencia registrada desde la tienda web',NULL,'cliente-6','WEB','semilla','2026-11-12 18:20-05'),
(3,'REGISTRADO','EN_EVALUACION','Asignado','atencion.lima','atencion.lima','BACKOFFICE','semilla','2026-11-13 08:00-05'),
(3,'EN_EVALUACION','CON_RESPUESTA','Respuesta registrada','atencion.lima','atencion.lima','BACKOFFICE','semilla','2026-11-13 10:30-05');

INSERT INTO atencion.outbox_evento (id, tipo_evento, version_payload, agregado_tipo, agregado_id, payload, usuario, instancia)
SELECT gen_random_uuid(), 'CasoRegistrado', 1, 'CASO', c.id::text,
       jsonb_build_object('casoId',c.id,'codigoCaso',c.codigo_caso,'codigoLibro',l.codigo,'clienteId',c.cliente_id,
                          'clienteNombre',c.cliente_nombre,'correo',cl.correo,'tipoCaso',c.tipo_caso,'motivo',c.motivo_codigo,
                          'motivoDescripcion',c.motivo_descripcion,'estado','REGISTRADO','pedidoId',c.pedido_id,
                          'pedidoCodigo',c.pedido_codigo,'fechaRegistro',c.fecha_registro,'fechaEvento',c.fecha_registro,
                          'usuario',c.registrado_por,'origen','SEMILLA'),
       c.registrado_por, 'semilla'
FROM atencion.caso_atencion c
JOIN crm.cliente cl ON cl.id = c.cliente_id
LEFT JOIN atencion.reclamo_libro l ON l.caso_id = c.id ORDER BY c.id;

INSERT INTO atencion.outbox_evento (id, tipo_evento, version_payload, agregado_tipo, agregado_id, payload, usuario, instancia)
SELECT gen_random_uuid(), 'CasoEstadoCambiado', 1, 'CASO', c.id::text,
       jsonb_build_object('casoId',c.id,'codigoCaso',c.codigo_caso,'clienteId',c.cliente_id,'clienteNombre',c.cliente_nombre,
                          'correo',cl.correo,'tipoCaso',c.tipo_caso,'motivo',c.motivo_codigo,'estadoAnterior',h.estado_anterior,
                          'estadoNuevo',c.estado,'pedidoCodigo',c.pedido_codigo,'fechaRegistro',c.fecha_registro,
                          'fechaEvento',h.fecha_hora,'usuario',h.usuario,'origen','SEMILLA'),
       h.usuario, 'semilla'
FROM atencion.caso_atencion c
JOIN crm.cliente cl ON cl.id = c.cliente_id
JOIN LATERAL (SELECT * FROM atencion.bitacora_reclamo x WHERE x.caso_id = c.id ORDER BY x.fecha_hora DESC, x.id DESC LIMIT 1) h ON true
ORDER BY c.id;

-- ------------------------------------------------------------ Eventos del CRM (altas)
INSERT INTO crm.outbox_evento (id, tipo_evento, version_payload, agregado_tipo, agregado_id, payload, usuario, instancia)
SELECT gen_random_uuid(), 'ClienteRegistrado', 1, 'CLIENTE', c.id::text,
       jsonb_build_object('clienteId',c.id,'codigo',c.codigo,'tipoCliente',c.tipo_cliente,'ciudad',c.ciudad,
                          'razonSocial',c.razon_social,'clienteNombre',c.razon_social,'correo',c.correo,
                          'fechaRegistro',c.creado_en,'fechaEvento',c.creado_en,'origen','SEMILLA'),
       c.creado_por, 'semilla'
FROM crm.cliente c ORDER BY c.id;

-- ------------------------------------------------------------ Notificaciones: plantillas y preferencias
INSERT INTO notificaciones.plantilla_notificacion (tipo, canal, asunto, cuerpo) VALUES
('PedidoConfirmado','EMAIL','Pedido {{codigo}} confirmado','Hola {{cliente}}: tu pedido {{codigo}} por S/ {{total}} fue confirmado (canal {{canal}}, sede {{sede}}).'),
('PedidoEstadoCambiado','EMAIL','Tu pedido {{codigo}} ahora está {{estado}}','Hola {{cliente}}: el pedido {{codigo}} cambió de {{estadoAnterior}} a {{estado}}. {{motivo}}'),
('CasoRegistrado','EMAIL','Registramos tu caso {{codigo}}','Hola {{cliente}}: registramos tu {{tipo}} {{codigo}} {{libro}}. Motivo: {{motivo}}.'),
('CasoEstadoCambiado','EMAIL','Tu caso {{codigo}} ahora está {{estado}}','Hola {{cliente}}: el caso {{codigo}} cambió de {{estadoAnterior}} a {{estado}}.'),
('RespuestaRegistrada','EMAIL','Respuesta a tu caso {{codigo}}','Hola {{cliente}}: registramos la siguiente respuesta para el caso {{codigo}}: {{respuesta}}'),
('ClienteRegistrado','EMAIL','Bienvenido(a) a HigiePro','Hola {{cliente}}: registramos tus datos como cliente {{codigo}}. Gracias por confiar en HigiePro.');

INSERT INTO notificaciones.preferencia_cliente (cliente_id, acepta_promociones, consentimiento_en) VALUES
(1,true,'2026-03-10 09:00-05'),(2,true,'2026-04-02 10:30-05'),(3,true,'2026-05-15 11:00-05'),(4,false,NULL),
(5,true,'2026-11-08 12:10-05'),(6,true,'2026-09-01 19:20-05'),(7,false,NULL),(8,true,'2026-11-25 17:05-05'),(9,false,NULL);

-- ------------------------------------------------------------ Dashboard: indicadores base (configuración)
INSERT INTO dashboard.definicion_indicador (codigo, nombre, descripcion, fuente, medida, filtros, agrupar_por, formato, visual, roles, orden, es_base) VALUES
('VENTAS_TOTAL','Ventas confirmadas','Suma de pedidos confirmados en el periodo (no anulados)','hechos_ventas','SUMAR_MONTO','[]',NULL,'moneda','kpi','GERENCIA_GENERAL,GERENCIA_COMERCIAL',10,true),
('PEDIDOS_TOTAL','Pedidos registrados','Pedidos creados en el periodo (todos los estados)','hechos_pedidos','CONTAR','[]',NULL,'numero','kpi','GERENCIA_GENERAL,GERENCIA_COMERCIAL',20,true),
('CLIENTES_CON_COMPRA','Clientes con compra','Clientes distintos con al menos un pedido confirmado','hechos_ventas','CONTAR_CLIENTES','[]',NULL,'numero','kpi','GERENCIA_GENERAL,GERENCIA_COMERCIAL',30,true),
('RECLAMOS_ABIERTOS','Reclamos e incidencias abiertos','Casos de tipo reclamo o incidencia que no están cerrados','hechos_casos','CONTAR','[{"campo":"tipo","op":"in","valor":["RECLAMO","INCIDENCIA"]},{"campo":"estado","op":"<>","valor":"CERRADO"}]',NULL,'numero','kpi','GERENCIA_GENERAL,GERENCIA_COMERCIAL',40,true),
('VENTAS_POR_CANAL','Ventas por canal','Ventas confirmadas agrupadas por canal de origen','hechos_ventas','SUMAR_MONTO','[]','canal','moneda','barras','GERENCIA_GENERAL,GERENCIA_COMERCIAL',50,true),
('VENTAS_POR_SEDE','Ventas por sede','Ventas confirmadas agrupadas por sede (Lima / Arequipa)','hechos_ventas','SUMAR_MONTO','[]','sede','moneda','torta','GERENCIA_GENERAL,GERENCIA_COMERCIAL',60,true),
('VENTAS_POR_DIA','Ventas por día','Evolución diaria de ventas confirmadas','hechos_ventas','SUMAR_MONTO','[]','dia','moneda','linea','GERENCIA_GENERAL,GERENCIA_COMERCIAL',70,true),
('PEDIDOS_POR_ESTADO','Pedidos por estado','Pedidos del periodo según su estado vigente','hechos_pedidos','CONTAR','[]','estado','numero','barras','GERENCIA_GENERAL,GERENCIA_COMERCIAL',80,true),
('CASOS_POR_TIPO','Casos de atención por tipo','Consultas, reclamos, incidencias y devoluciones registrados','hechos_casos','CONTAR','[]','tipo','numero','barras','GERENCIA_GENERAL,GERENCIA_COMERCIAL',90,true),
('CLIENTES_NUEVOS','Clientes nuevos','Clientes registrados en el periodo','hecho_cliente','CONTAR','[]',NULL,'numero','kpi','GERENCIA_GENERAL,GERENCIA_COMERCIAL',35,true);
