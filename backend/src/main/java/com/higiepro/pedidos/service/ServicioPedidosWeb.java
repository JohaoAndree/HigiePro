package com.higiepro.pedidos.service;

import com.higiepro.clientes.api.ConsultaClientes;
import com.higiepro.clientes.api.ConsultaClientes.ClienteResumen;
import com.higiepro.comun.ErrorNegocio;
import com.higiepro.comun.Instancia;
import com.higiepro.comun.Outbox;
import com.higiepro.comun.Parametros;
import com.higiepro.integracion.api.CatalogoMaestro;
import com.higiepro.integracion.api.CatalogoMaestro.ProductoMaestro;
import com.higiepro.pedidos.api.GestionPedidos;
import com.higiepro.pedidos.domain.DetallePedido;
import com.higiepro.pedidos.domain.EstadoPedido;
import com.higiepro.pedidos.domain.Pedido;
import com.higiepro.pedidos.domain.PedidoRepositorio;
import jakarta.persistence.EntityManager;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.jdbc.core.namedparam.MapSqlParameterSource;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionTemplate;

import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.time.OffsetDateTime;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HexFormat;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.stream.Collectors;

/**
 * Recepción de pedidos del canal web (RF2.10, RF4.9, RF4.10) con las MISMAS reglas de reserva del canal B2B.
 * Idempotencia (ESCC-10): UNIQUE(clave) en pedidos.clave_operacion; la clave se inserta antes de reservar para
 * que dos solicitudes con la misma clave se serialicen en la base de datos.
 */
@Service
public class ServicioPedidosWeb implements GestionPedidos {
    private final PedidoRepositorio repo;
    private final EntityManager em;
    private final NamedParameterJdbcTemplate jdbc;
    private final CatalogoMaestro catalogo;
    private final ReservaStockService stock;
    private final HistorialPedidos historial;
    private final Outbox outbox;
    private final RegistroRechazos rechazos;
    private final VerificadorInventario verificador;
    private final ServicioPedidos pedidos;
    private final ConsultaClientes clientes;
    private final Parametros parametros;
    private final Instancia instancia;
    private final TransactionTemplate tx;
    private final TransactionTemplate txLectura;
    private final int horasClave;
    private final double relojFactor;

    public ServicioPedidosWeb(PedidoRepositorio repo, EntityManager em, NamedParameterJdbcTemplate jdbc, CatalogoMaestro catalogo,
                              ReservaStockService stock, HistorialPedidos historial, Outbox outbox, RegistroRechazos rechazos,
                              VerificadorInventario verificador, ServicioPedidos pedidos, ConsultaClientes clientes,
                              Parametros parametros, Instancia instancia, PlatformTransactionManager tm,
                              @Value("${higiepro.clave-operacion-horas}") int horasClave,
                              @Value("${higiepro.reloj.factor:1}") double relojFactor) {
        this.repo = repo;
        this.em = em;
        this.jdbc = jdbc;
        this.catalogo = catalogo;
        this.stock = stock;
        this.historial = historial;
        this.outbox = outbox;
        this.rechazos = rechazos;
        this.verificador = verificador;
        this.pedidos = pedidos;
        this.clientes = clientes;
        this.parametros = parametros;
        this.instancia = instancia;
        this.tx = new TransactionTemplate(tm);
        this.txLectura = new TransactionTemplate(tm);
        this.txLectura.setReadOnly(true);
        this.horasClave = horasClave;
        this.relojFactor = relojFactor < 1 ? 1 : relojFactor;
    }

    private record Clave(String clave, long pedidoId, long clienteId, String huella, int usos) {}

    private record Intento(ResultadoPedidoWeb creado, boolean claveExistente) {}

    @Override
    public ResultadoPedidoWeb crearPedidoWeb(SolicitudPedidoWeb s) {
        if (s.claveOperacion() == null || s.claveOperacion().isBlank() || s.claveOperacion().length() > 80) {
            throw ErrorNegocio.invalido("CLAVE_OPERACION_REQUERIDA", "Falta la clave de operación (Idempotency-Key)");
        }
        if (s.lineas() == null || s.lineas().isEmpty()) throw ErrorNegocio.invalido("CARRITO_VACIO", "El carrito está vacío");
        List<LineaSolicitada> lineas = new ArrayList<>(s.lineas());
        lineas.sort(Comparator.comparing(LineaSolicitada::sku));
        if (lineas.stream().map(LineaSolicitada::sku).distinct().count() != lineas.size()) {
            throw ErrorNegocio.invalido("SKU_REPETIDO", "Un producto aparece dos veces en la compra");
        }
        String huella = huella(s.clienteId(), s.sede(), lineas);

        // Camino rápido: la clave ya fue confirmada antes (reintento o doble clic tardío).
        Optional<Clave> previa = buscarClave(s.claveOperacion());
        if (previa.isPresent()) return manejarRepetida(previa.get(), huella, s);

        Map<String, ProductoMaestro> productos = catalogo.productos(lineas.stream().map(LineaSolicitada::sku).toList());
        List<Map<String, Object>> cambios = new ArrayList<>();
        for (LineaSolicitada l : lineas) {
            ProductoMaestro pm = productos.get(l.sku());
            if (pm == null || !pm.activo()) throw ErrorNegocio.invalido("PRODUCTO_NO_HABILITADO", "Producto no disponible: " + l.sku());
            if (l.cantidad() <= 0) throw ErrorNegocio.invalido("CANTIDAD_INVALIDA", "Cantidad inválida para " + l.sku());
            if (l.precioAceptado() == null || pm.precioVigente().compareTo(l.precioAceptado()) != 0) {
                Map<String, Object> c = new LinkedHashMap<>();
                c.put("sku", l.sku());
                c.put("precioAceptado", l.precioAceptado());
                c.put("precioVigente", pm.precioVigente());
                cambios.add(c);
            }
        }
        if (!cambios.isEmpty()) {
            rechazos.registrar("CHECKOUT_WEB", "ECOMMERCE", s.clienteId(), null, s.usuario(), "PRECIO_CAMBIO", Map.of("cambios", cambios, "clave", s.claveOperacion()));
            throw ErrorNegocio.conflicto("PRECIO_CAMBIO", "El precio vigente cambió; revise el resumen antes de pagar. No se generó pedido ni cobro.", Map.of("cambios", cambios));
        }
        List<String> skus = lineas.stream().map(LineaSolicitada::sku).toList();
        VerificadorInventario.Verificacion v = verificador.verificar(skus, s.sede());
        String correo = (s.clienteCorreo() != null && !s.clienteCorreo().isBlank())
                ? s.clienteCorreo()
                : clientes.obtener(s.clienteId()).map(ClienteResumen::correo).orElse(null);

        Intento intento;
        try {
            intento = tx.execute(st -> {
                long pedidoId = pedidos.siguienteId();
                int insertadas = jdbc.update("INSERT INTO pedidos.clave_operacion (clave, pedido_id, cliente_id, huella_contenido, expira_en) "
                                + "VALUES (:k, :p, :c, :h, clock_timestamp() + make_interval(hours => :horas)) ON CONFLICT (clave) DO NOTHING",
                        new MapSqlParameterSource("k", s.claveOperacion()).addValue("p", pedidoId).addValue("c", s.clienteId())
                                .addValue("h", huella).addValue("horas", horasClave));
                if (insertadas == 0) {
                    st.setRollbackOnly();
                    return new Intento(null, true);
                }
                Pedido p = new Pedido(pedidoId, pedidos.nuevoCodigo(), s.clienteId(), s.clienteNombre(), s.tipoCliente(), "ECOMMERCE", s.sede(),
                        BigDecimal.ZERO, null, s.usuario());
                p.setClaveOperacion(s.claveOperacion());
                for (LineaSolicitada l : lineas) {
                    ProductoMaestro pm = productos.get(l.sku());
                    p.agregarDetalle(new DetallePedido(pm.sku(), pm.descripcionLinea(), pm.unidad(), l.cantidad(), pm.precioVigente(), pm.precioVigente()));
                }
                em.persist(p);
                em.flush();
                historial.registrar(pedidoId, null, EstadoPedido.PENDIENTE.name(), s.usuario(), "ECOMMERCE", "Registro del pedido web (clave " + s.claveOperacion() + ")");
                List<Map<String, Object>> faltantes = new ArrayList<>();
                for (DetallePedido d : p.getDetalles().stream().sorted(Comparator.comparing(DetallePedido::getSku)).toList()) {
                    if (!stock.reservar(d.getSku(), s.sede(), d.getCantidad())) {
                        faltantes.add(pedidos.faltante(d.getSku(), d.getDescripcion(), d.getCantidad(), s.sede()));
                    }
                }
                OffsetDateTime marca = stock.relojBaseDatos();
                if (!faltantes.isEmpty()) throw new StockInsuficiente(faltantes, marca);
                long vigencia = parametros.vigenciaReservaWebSegundos();
                OffsetDateTime vence = marca.plusSeconds(vigencia);
                for (DetallePedido d : p.getDetalles()) stock.insertarReserva(pedidoId, d.getSku(), s.sede(), d.getCantidad(), vence);
                p.setVencePagoEn(vence);
                p.setStockVerificado(v.verificado());
                p.cambiarEstado(EstadoPedido.PENDIENTE_PAGO, s.usuario());
                em.flush();
                historial.registrar(pedidoId, EstadoPedido.PENDIENTE.name(), EstadoPedido.PENDIENTE_PAGO.name(), s.usuario(), "ECOMMERCE",
                        "Reserva temporal de " + parametros.reservaWebMinutos() + " min" + (relojFactor > 1 ? " (reloj ×" + relojFactor + ": " + vigencia + " s)" : ""));
                Map<String, Object> pl = pedidos.payload(p, correo, s.usuario());
                pl.put("claveOperacion", s.claveOperacion());
                pl.put("vencePagoEn", vence);
                outbox.publicar(Outbox.Esquema.pedidos, "PedidoRegistrado", "PEDIDO", pedidoId, pl, s.usuario());
                outbox.publicar(Outbox.Esquema.pedidos, "StockReservado", "PEDIDO", pedidoId, pedidos.itemsPayload(p), s.usuario());
                return new Intento(new ResultadoPedidoWeb(resumen(p), false, 1, marca, v.comoMapa()), false);
            });
        } catch (DataIntegrityViolationException e) {
            Optional<Clave> yaRegistrada = buscarClave(s.claveOperacion());
            if (yaRegistrada.isPresent()) return manejarRepetida(yaRegistrada.get(), huella, s);
            throw e;
        } catch (StockInsuficiente e) {
            Map<String, Object> det = new LinkedHashMap<>();
            det.put("faltantes", e.faltantes());
            det.put("detectadoEn", e.detectadoEn());
            det.put("clave", s.claveOperacion());
            Long rechazoId = rechazos.registrar("CHECKOUT_WEB", "ECOMMERCE", s.clienteId(), null, s.usuario(), "STOCK_INSUFICIENTE", det);
            det.put("rechazoId", rechazoId);
            det.put("verificacionInventario", v.comoMapa());
            det.put("instancia", instancia.nombre());
            throw ErrorNegocio.conflicto("STOCK_INSUFICIENTE", "Disponibilidad insuficiente: " + ServicioPedidos.resumenFaltantes(e.faltantes())
                    + ". No se generó el pedido ni se reservó ninguna línea.", det);
        }
        if (intento != null && intento.claveExistente()) {
            // Otra solicitud con la misma clave terminó primero (esta esperó su confirmación en la BD).
            return manejarRepetida(buscarClave(s.claveOperacion()).orElseThrow(() -> ErrorNegocio.conflicto("CLAVE_EN_USO", "Reintente en unos segundos")), huella, s);
        }
        return intento == null ? null : intento.creado();
    }

    private ResultadoPedidoWeb manejarRepetida(Clave k, String huella, SolicitudPedidoWeb s) {
        if (!k.huella().equals(huella) || k.clienteId() != s.clienteId()) {
            Map<String, Object> det = new LinkedHashMap<>();
            det.put("clave", k.clave());
            det.put("pedidoExistenteId", k.pedidoId());
            rechazos.registrar("CHECKOUT_WEB", "ECOMMERCE", s.clienteId(), k.pedidoId(), s.usuario(), "IDEMPOTENCIA_CONFLICTO", det);
            throw ErrorNegocio.conflicto("IDEMPOTENCIA_CONFLICTO", "La clave de operación ya se usó para otra compra con contenido distinto. "
                    + "No se creó un nuevo pedido ni una nueva reserva.", det);
        }
        Integer usos = tx.execute(st -> jdbc.queryForObject("UPDATE pedidos.clave_operacion SET usos = usos + 1, ultimo_uso_en = clock_timestamp() WHERE clave = :k RETURNING usos",
                Map.of("k", k.clave()), Integer.class));
        // Lectura dentro de una transacción explícita: una llamada interna a obtenerDetalle() no pasaría por el proxy
        // de @Transactional y las líneas (carga diferida) quedarían sin sesión.
        PedidoResumen existente = tx.execute(st -> repo.findById(k.pedidoId()).map(this::resumen).orElseThrow());
        return new ResultadoPedidoWeb(existente, true, usos == null ? k.usos() : usos, null, null);
    }

    private Optional<Clave> buscarClave(String clave) {
        return jdbc.query("SELECT clave, pedido_id, cliente_id, huella_contenido, usos FROM pedidos.clave_operacion WHERE clave = :k",
                Map.of("k", clave), (rs, i) -> new Clave(rs.getString(1), rs.getLong(2), rs.getLong(3), rs.getString(4), rs.getInt(5))).stream().findFirst();
    }

    static String huella(long clienteId, String sede, List<LineaSolicitada> lineas) {
        String contenido = clienteId + "|" + sede + "|" + lineas.stream()
                .map(l -> l.sku() + ":" + l.cantidad() + ":" + (l.precioAceptado() == null ? "" : l.precioAceptado().stripTrailingZeros().toPlainString()))
                .collect(Collectors.joining(","));
        try {
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(contenido.getBytes(StandardCharsets.UTF_8)));
        } catch (Exception e) {
            throw new IllegalStateException(e);
        }
    }

    // ------------------------------------------------------------------ pago (callback de la pasarela, vía E-commerce)
    @Override
    public ResultadoTransicion confirmarPagoAprobado(long pedidoId, String referenciaPago) {
        Long clienteId = txLectura.execute(st -> repo.findById(pedidoId).orElseThrow(() -> ServicioPedidos.noExiste(pedidoId)).getClienteId());
        String correo = clienteId == null ? null : clientes.obtener(clienteId).map(ClienteResumen::correo).orElse(null);
        return tx.execute(st -> {
            Pedido p = repo.bloquear(pedidoId).orElseThrow(() -> ServicioPedidos.noExiste(pedidoId));
            EstadoPedido origen = p.getEstado();
            if (origen != EstadoPedido.PENDIENTE_PAGO) {
                String resultado = origen == EstadoPedido.CANCELADO ? "PAGO_TARDIO_PEDIDO_CANCELADO" : "SIN_CAMBIOS";
                return new ResultadoTransicion(pedidoId, p.getCodigo(), origen.name(), origen.name(), resultado);
            }
            EstadoPedido destino = p.isStockVerificado() ? EstadoPedido.CONFIRMADO : EstadoPedido.PENDIENTE_VERIFICACION;
            stock.quitarVencimiento(pedidoId);
            if (destino == EstadoPedido.CONFIRMADO) p.setConfirmadoEn(OffsetDateTime.now());
            p.cambiarEstado(destino, "pasarela");
            em.flush();
            historial.registrar(pedidoId, origen.name(), destino.name(), "pasarela", "INTEGRACION", "Pago aprobado por la pasarela (ficticia), ref " + referenciaPago);
            Map<String, Object> pl = pedidos.payload(p, correo, "pasarela");
            pl.put("referenciaPago", referenciaPago);
            if (destino == EstadoPedido.CONFIRMADO) {
                pl.put("fechaConfirmacion", p.getConfirmadoEn());
                outbox.publicar(Outbox.Esquema.pedidos, "PedidoConfirmado", "PEDIDO", pedidoId, pl, "pasarela");
            } else {
                pl.put("estadoAnterior", origen.name());
                pl.put("estadoNuevo", destino.name());
                outbox.publicar(Outbox.Esquema.pedidos, "PedidoEstadoCambiado", "PEDIDO", pedidoId, pl, "pasarela");
            }
            return new ResultadoTransicion(pedidoId, p.getCodigo(), origen.name(), destino.name(), "APLICADO");
        });
    }

    @Override
    public ResultadoTransicion cancelarPorPagoRechazado(long pedidoId, String referenciaPago) {
        Long clienteId = txLectura.execute(st -> repo.findById(pedidoId).orElseThrow(() -> ServicioPedidos.noExiste(pedidoId)).getClienteId());
        String correo = clienteId == null ? null : clientes.obtener(clienteId).map(ClienteResumen::correo).orElse(null);
        return tx.execute(st -> {
            Pedido p = repo.bloquear(pedidoId).orElseThrow(() -> ServicioPedidos.noExiste(pedidoId));
            EstadoPedido origen = p.getEstado();
            if (origen != EstadoPedido.PENDIENTE_PAGO) {
                return new ResultadoTransicion(pedidoId, p.getCodigo(), origen.name(), origen.name(), "SIN_CAMBIOS");
            }
            for (ReservaStockService.Reserva r : stock.cerrarReservas(pedidoId, "LIBERADA", "Pago rechazado " + referenciaPago)) {
                stock.liberar(r.sku(), r.sede(), r.cantidad());
            }
            p.cambiarEstado(EstadoPedido.CANCELADO, "pasarela");
            em.flush();
            historial.registrar(pedidoId, origen.name(), EstadoPedido.CANCELADO.name(), "pasarela", "INTEGRACION", "Pago rechazado (ficticio), ref " + referenciaPago + "; reserva liberada");
            Map<String, Object> pl = pedidos.payload(p, correo, "pasarela");
            pl.put("estadoAnterior", origen.name());
            pl.put("estadoNuevo", EstadoPedido.CANCELADO.name());
            pl.put("motivo", "Pago rechazado");
            outbox.publicar(Outbox.Esquema.pedidos, "PedidoEstadoCambiado", "PEDIDO", pedidoId, pl, "pasarela");
            return new ResultadoTransicion(pedidoId, p.getCodigo(), origen.name(), EstadoPedido.CANCELADO.name(), "APLICADO");
        });
    }

    // ------------------------------------------------------------------ consultas para otros módulos
    @Override
    @Transactional(readOnly = true)
    public Optional<PedidoResumen> obtenerDetalle(long pedidoId) {
        return repo.findById(pedidoId).map(this::resumen);
    }

    PedidoResumen resumen(Pedido p) {
        List<Linea> lineas = p.getDetalles().stream()
                .map(d -> new Linea(d.getSku(), d.getDescripcion(), d.getCantidad(), d.getPrecioUnitario(), d.getSubtotal())).toList();
        return new PedidoResumen(p.getId(), p.getCodigo(), p.getClienteId(), p.getClienteNombre(), p.getCanal(), p.getSede(), p.getEstado().name(),
                p.getTotal(), p.getCreadoEn(), p.getConfirmadoEn(), p.getVencePagoEn(), p.isStockVerificado(), lineas);
    }

    @Override
    @Transactional(readOnly = true)
    public List<PedidoResumen> pedidosDeCliente(long clienteId, int limite) {
        List<Long> ids = jdbc.queryForList("SELECT id FROM pedidos.pedido WHERE cliente_id = :c ORDER BY creado_en DESC LIMIT :l",
                Map.of("c", clienteId, "l", Math.min(Math.max(limite, 1), 100)), Long.class);
        return ids.stream().map(id -> repo.findById(id).map(this::resumen).orElseThrow()).toList();
    }

    @Override
    public List<VentaConfirmada> ventasConfirmadas(OffsetDateTime desde, OffsetDateTime hasta) {
        return jdbc.query("SELECT id, codigo, canal, sede, total, confirmado_en, estado FROM pedidos.pedido WHERE confirmado_en >= :d AND confirmado_en < :h ORDER BY confirmado_en",
                Map.of("d", desde, "h", hasta), (rs, i) -> new VentaConfirmada(rs.getLong(1), rs.getString(2), rs.getString(3), rs.getString(4),
                        rs.getBigDecimal(5), rs.getObject(6, OffsetDateTime.class), rs.getString(7)));
    }

    @Override
    public Map<String, Long> pedidosPorEstado(OffsetDateTime desde, OffsetDateTime hasta) {
        Map<String, Long> r = new LinkedHashMap<>();
        jdbc.query("SELECT estado, count(*) FROM pedidos.pedido WHERE creado_en >= :d AND creado_en < :h GROUP BY estado ORDER BY estado",
                Map.of("d", desde, "h", hasta), rs -> {
                    r.put(rs.getString(1), rs.getLong(2));
                });
        return r;
    }

    /** Retención de 24 h de las claves de operación (4.4 D6). */
    @Scheduled(fixedDelay = 600_000, initialDelay = 120_000)
    public void depurarClavesVencidas() {
        jdbc.update("DELETE FROM pedidos.clave_operacion WHERE expira_en < clock_timestamp()", Map.of());
    }
}
