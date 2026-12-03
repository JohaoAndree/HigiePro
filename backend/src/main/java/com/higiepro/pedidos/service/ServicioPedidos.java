package com.higiepro.pedidos.service;

import com.higiepro.clientes.api.ConsultaClientes;
import com.higiepro.clientes.api.ConsultaClientes.ClienteResumen;
import com.higiepro.comun.ErrorNegocio;
import com.higiepro.comun.Instancia;
import com.higiepro.comun.Outbox;
import com.higiepro.comun.Pagina;
import com.higiepro.integracion.api.CatalogoMaestro;
import com.higiepro.integracion.api.CatalogoMaestro.ProductoMaestro;
import com.higiepro.integracion.api.PuertoInventario;
import com.higiepro.pedidos.api.ConsultaDisponibilidad.Disponibilidad;
import com.higiepro.pedidos.domain.DetallePedido;
import com.higiepro.pedidos.domain.EstadoPedido;
import com.higiepro.pedidos.domain.Pedido;
import com.higiepro.pedidos.domain.PedidoRepositorio;
import com.higiepro.seguridad.UsuarioActual;
import jakarta.persistence.EntityManager;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;
import org.springframework.jdbc.core.namedparam.MapSqlParameterSource;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionTemplate;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.OffsetDateTime;
import java.time.Year;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;

/** Casos de uso de Pedidos en el back-office (P-03): RF2.1–RF2.9. */
@Service
public class ServicioPedidos {

    public record LineaSolicitud(@NotBlank(message = "Seleccione un producto") String sku,
                                 @Min(value = 1, message = "La cantidad debe ser mayor a cero") int cantidad) {}

    public record SolicitudPedido(@NotNull(message = "Seleccione un cliente") Long clienteId,
                                  @Pattern(regexp = "LIMA|AREQUIPA") String sede,
                                  @Pattern(regexp = "B2B|TIENDA") String canal,
                                  @Size(max = 500) String observacion,
                                  @NotEmpty(message = "Agregue al menos un producto") @Valid List<LineaSolicitud> lineas) {}

    public record ModificacionPedido(@NotNull Integer version, @Size(max = 500) String observacion,
                                     @NotEmpty @Valid List<LineaSolicitud> lineas) {}

    public record CambioEstadoPedido(@NotBlank String estado, @Size(max = 300) String motivo, Integer version) {}

    private final PedidoRepositorio repo;
    private final EntityManager em;
    private final NamedParameterJdbcTemplate jdbc;
    private final ConsultaClientes clientes;
    private final CatalogoMaestro catalogo;
    private final ReservaStockService stock;
    private final HistorialPedidos historial;
    private final Outbox outbox;
    private final RegistroRechazos rechazos;
    private final VerificadorInventario verificador;
    private final PuertoInventario inventario;
    private final Instancia instancia;
    private final TransactionTemplate tx;
    private final TransactionTemplate txLectura;

    public ServicioPedidos(PedidoRepositorio repo, EntityManager em, NamedParameterJdbcTemplate jdbc, ConsultaClientes clientes,
                           CatalogoMaestro catalogo, ReservaStockService stock, HistorialPedidos historial, Outbox outbox,
                           RegistroRechazos rechazos, VerificadorInventario verificador, PuertoInventario inventario,
                           Instancia instancia, PlatformTransactionManager tm) {
        this.repo = repo;
        this.em = em;
        this.jdbc = jdbc;
        this.clientes = clientes;
        this.catalogo = catalogo;
        this.stock = stock;
        this.historial = historial;
        this.outbox = outbox;
        this.rechazos = rechazos;
        this.verificador = verificador;
        this.inventario = inventario;
        this.instancia = instancia;
        this.tx = new TransactionTemplate(tm);
        this.txLectura = new TransactionTemplate(tm);
        this.txLectura.setReadOnly(true);
    }

    // ------------------------------------------------------------------ RF2.1 – RF2.3
    public Map<String, Object> crear(SolicitudPedido s) {
        ClienteResumen c = clientes.obtener(s.clienteId())
                .orElseThrow(() -> ErrorNegocio.invalido("CLIENTE_NO_EXISTE", "El cliente " + s.clienteId() + " no está registrado en el CRM"));
        if (!c.activo()) throw ErrorNegocio.conflicto("CLIENTE_INACTIVO", "El cliente " + c.codigo() + " está INACTIVO; reactívelo en el CRM antes de registrar pedidos");
        Map<String, Integer> lineas = unificar(s.lineas());
        Map<String, ProductoMaestro> productos = productosHabilitados(lineas.keySet());
        BigDecimal descuento = clientes.condiciones(c.id()).map(ConsultaClientes.CondicionesComerciales::descuentoPct).orElse(BigDecimal.ZERO);
        String usuario = UsuarioActual.nombre();
        String canal = s.canal() == null ? "B2B" : s.canal();
        String sede = s.sede() == null ? c.ciudad() : s.sede();
        Long pedidoId = tx.execute(st -> {
            Pedido p = new Pedido(siguienteId(), nuevoCodigo(), c.id(), c.razonSocial(), c.tipoCliente(), canal, sede, descuento, s.observacion(), usuario);
            lineas.forEach((sku, cant) -> p.agregarDetalle(detalle(productos.get(sku), cant, descuento)));
            em.persist(p);
            em.flush();
            historial.registrar(p.getId(), null, EstadoPedido.PENDIENTE.name(), usuario, canal, "Registro del pedido");
            outbox.publicar(Outbox.Esquema.pedidos, "PedidoRegistrado", "PEDIDO", p.getId(), payload(p, c.correo(), usuario), usuario);
            return p.getId();
        });
        return detalle(pedidoId);
    }

    // ------------------------------------------------------------------ RF2.6 (ESC-PED-05)
    @Transactional
    public Map<String, Object> modificar(long id, ModificacionPedido m) {
        Pedido p = repo.findById(id).orElseThrow(() -> noExiste(id));
        if (!p.getVersion().equals(m.version())) {
            throw ErrorNegocio.conflicto("CONFLICTO_VERSION", "Otro usuario (" + p.getActualizadoPor() + ") modificó el pedido " + p.getCodigo()
                    + " después de que usted lo abrió. Sus cambios no se aplicaron.", Map.of("versionLeida", m.version(), "versionActual", p.getVersion(),
                    "modificadoPor", p.getActualizadoPor(), "modificadoEn", p.getActualizadoEn()));
        }
        if (p.getEstado() != EstadoPedido.PENDIENTE) {
            throw ErrorNegocio.conflicto("PEDIDO_NO_MODIFICABLE", "Solo se modifican pedidos PENDIENTES; " + p.getCodigo() + " está " + p.getEstado());
        }
        Map<String, Integer> lineas = unificar(m.lineas());
        Map<String, ProductoMaestro> productos = productosHabilitados(lineas.keySet());
        p.getDetalles().removeIf(d -> !lineas.containsKey(d.getSku()));
        Set<String> existentes = p.getDetalles().stream().map(DetallePedido::getSku).collect(Collectors.toSet());
        for (DetallePedido d : p.getDetalles()) d.actualizarCantidad(lineas.get(d.getSku()));
        lineas.forEach((sku, cant) -> {
            if (!existentes.contains(sku)) p.agregarDetalle(detalle(productos.get(sku), cant, p.getDescuentoPct()));
        });
        p.recalcularTotal();
        p.setObservacion(m.observacion());
        String usuario = UsuarioActual.nombre();
        p.tocar(usuario);
        em.flush();
        historial.registrar(id, p.getEstado().name(), p.getEstado().name(), usuario, "BACKOFFICE", "Detalle modificado (versión " + p.getVersion() + ")");
        return detalle(id);
    }

    // ------------------------------------------------------------------ RF2.7 (ESCC-09)
    public Map<String, Object> confirmar(long id, Integer versionEsperada) {
        String usuario = UsuarioActual.nombre();
        record Foto(EstadoPedido estado, String sede, List<String> skus, Integer version, Long clienteId, String canal) {}
        Foto foto = txLectura.execute(st -> {
            Pedido p = repo.findById(id).orElseThrow(() -> noExiste(id));
            return new Foto(p.getEstado(), p.getSede(), p.getDetalles().stream().map(DetallePedido::getSku).sorted().toList(),
                    p.getVersion(), p.getClienteId(), p.getCanal());
        });
        if (foto.estado().confirmadoOPosterior() || foto.estado() == EstadoPedido.PENDIENTE_VERIFICACION) {
            return repetido(id, "YA_CONFIRMADO");
        }
        if (foto.estado() != EstadoPedido.PENDIENTE) {
            throw ErrorNegocio.conflicto("TRANSICION_INVALIDA", "El pedido está " + foto.estado() + " y no puede confirmarse");
        }
        if (versionEsperada != null && !versionEsperada.equals(foto.version())) {
            throw ErrorNegocio.conflicto("CONFLICTO_VERSION", "El pedido cambió desde que lo abrió (versión " + versionEsperada + " → " + foto.version() + "). Recargue.");
        }
        if (foto.skus().isEmpty()) throw ErrorNegocio.invalido("SIN_PRODUCTOS", "El pedido no tiene productos");

        // Lecturas externas (CRM e inventario legado) FUERA de la transacción de escritura (C-04, ESCC-09).
        ClienteResumen cliente = clientes.obtener(foto.clienteId())
                .orElseThrow(() -> ErrorNegocio.conflicto("CLIENTE_NO_EXISTE", "Cliente inexistente"));
        if (!cliente.activo()) throw ErrorNegocio.conflicto("CLIENTE_INACTIVO", "El cliente " + cliente.codigo() + " está INACTIVO");
        BigDecimal lineaCredito = clientes.condiciones(foto.clienteId())
                .map(ConsultaClientes.CondicionesComerciales::lineaCredito).orElse(BigDecimal.ZERO);

        // 1) Stock vigente del legado FUERA de la transacción (no se retienen bloqueos esperando la red).
        VerificadorInventario.Verificacion v = verificador.verificar(foto.skus(), foto.sede());
        try {
            // 2) Transacción corta: bloqueo del pedido + reserva condicional por SKU en orden + estado + historial + outbox.
            return tx.execute(st -> {
                Pedido p = repo.bloquear(id).orElseThrow(() -> noExiste(id));
                if (p.getEstado().confirmadoOPosterior() || p.getEstado() == EstadoPedido.PENDIENTE_VERIFICACION) {
                    return repetidoInterno(p, "YA_CONFIRMADO");
                }
                if (p.getEstado() != EstadoPedido.PENDIENTE) {
                    throw ErrorNegocio.conflicto("TRANSICION_INVALIDA", "El pedido está " + p.getEstado() + " y no puede confirmarse");
                }
                validarCredito(p, lineaCredito);
                List<DetallePedido> lineas = new ArrayList<>(p.getDetalles());
                lineas.sort(Comparator.comparing(DetallePedido::getSku));
                List<Map<String, Object>> faltantes = new ArrayList<>();
                for (DetallePedido d : lineas) {
                    if (!stock.reservar(d.getSku(), p.getSede(), d.getCantidad())) faltantes.add(faltante(d.getSku(), d.getDescripcion(), d.getCantidad(), p.getSede()));
                }
                OffsetDateTime marca = stock.relojBaseDatos();
                if (!faltantes.isEmpty()) throw new StockInsuficiente(faltantes, marca);
                for (DetallePedido d : lineas) stock.insertarReserva(p.getId(), d.getSku(), p.getSede(), d.getCantidad(), null);
                EstadoPedido destino = v.verificado() ? EstadoPedido.CONFIRMADO : EstadoPedido.PENDIENTE_VERIFICACION;
                p.setStockVerificado(v.verificado());
                if (destino == EstadoPedido.CONFIRMADO) p.setConfirmadoEn(OffsetDateTime.now());
                p.cambiarEstado(destino, usuario);
                em.flush();
                historial.registrar(id, EstadoPedido.PENDIENTE.name(), destino.name(), usuario, p.getCanal(),
                        destino == EstadoPedido.CONFIRMADO ? "Reserva atómica aprobada (stock verificado con " + v.adaptador() + ")"
                                : "Inventario no disponible (" + v.motivo() + "): reserva sobre la copia local, pendiente de verificación");
                Map<String, Object> pl = payload(p, cliente.correo(), usuario);
                UUID evento;
                if (destino == EstadoPedido.CONFIRMADO) {
                    pl.put("fechaConfirmacion", p.getConfirmadoEn());
                    evento = outbox.publicar(Outbox.Esquema.pedidos, "PedidoConfirmado", "PEDIDO", id, pl, usuario);
                } else {
                    pl.put("estadoAnterior", EstadoPedido.PENDIENTE.name());
                    pl.put("estadoNuevo", destino.name());
                    evento = outbox.publicar(Outbox.Esquema.pedidos, "PedidoEstadoCambiado", "PEDIDO", id, pl, usuario);
                }
                outbox.publicar(Outbox.Esquema.pedidos, "StockReservado", "PEDIDO", id, itemsPayload(p), usuario);
                Map<String, Object> r = new LinkedHashMap<>();
                r.put("resultado", destino.name());
                r.put("pedido", vistaBasica(p));
                r.put("reservaEjecutadaEn", marca);
                r.put("verificacionInventario", v.comoMapa());
                r.put("eventoId", evento);
                r.put("instancia", instancia.nombre());
                return r;
            });
        } catch (StockInsuficiente e) {
            Map<String, Object> det = new LinkedHashMap<>();
            det.put("faltantes", e.faltantes());
            det.put("detectadoEn", e.detectadoEn());
            Long rechazoId = rechazos.registrar("CONFIRMAR_PEDIDO", foto.canal(), foto.clienteId(), id, usuario, "STOCK_INSUFICIENTE", det);
            det.put("pedidoId", id);
            det.put("estadoPedido", EstadoPedido.PENDIENTE.name());
            det.put("rechazoId", rechazoId);
            det.put("verificacionInventario", v.comoMapa());
            det.put("instancia", instancia.nombre());
            throw ErrorNegocio.conflicto("STOCK_INSUFICIENTE", "Disponibilidad insuficiente: " + resumenFaltantes(e.faltantes())
                    + ". El pedido sigue PENDIENTE y no se reservó ninguna línea.", det);
        } catch (ErrorNegocio e) {
            if ("CREDITO_INSUFICIENTE".equals(e.getCodigo())) {
                rechazos.registrar("CONFIRMAR_PEDIDO", foto.canal(), foto.clienteId(), id, usuario, "CREDITO_INSUFICIENTE", e.getDetalle());
            }
            throw e;
        }
    }

    private void validarCredito(Pedido p, BigDecimal lineaCredito) {
        if (lineaCredito == null || lineaCredito.signum() <= 0) return; // sin línea asignada: pago contado
        BigDecimal expuesto = jdbc.queryForObject("SELECT coalesce(sum(total),0) FROM pedidos.pedido WHERE cliente_id = :c AND canal <> 'ECOMMERCE' "
                + "AND estado IN ('CONFIRMADO','EN_PREPARACION','DESPACHADO','PENDIENTE_VERIFICACION') AND id <> :p", Map.of("c", p.getClienteId(), "p", p.getId()), BigDecimal.class);
        BigDecimal requerido = (expuesto == null ? BigDecimal.ZERO : expuesto).add(p.getTotal());
        if (requerido.compareTo(lineaCredito) > 0) {
            throw ErrorNegocio.conflicto("CREDITO_INSUFICIENTE", "La línea de crédito (S/ " + lineaCredito + ") no cubre el pedido: comprometido S/ " + expuesto + " + S/ " + p.getTotal(),
                    Map.of("lineaCredito", lineaCredito, "comprometido", expuesto == null ? BigDecimal.ZERO : expuesto, "pedido", p.getTotal()));
        }
    }

    // ------------------------------------------------------------------ RF2.9 (ESCC-14)
    public Map<String, Object> cambiarEstado(long id, CambioEstadoPedido c) {
        EstadoPedido destino;
        try {
            destino = EstadoPedido.valueOf(c.estado());
        } catch (IllegalArgumentException e) {
            throw ErrorNegocio.invalido("ESTADO_DESCONOCIDO", "Estado desconocido: " + c.estado());
        }
        String usuario = UsuarioActual.nombre();
        Long clienteId = txLectura.execute(st -> repo.findById(id).orElseThrow(() -> noExiste(id)).getClienteId());
        String correo = clienteId == null ? null : clientes.obtener(clienteId).map(ClienteResumen::correo).orElse(null);
        List<ReservaStockService.Reserva> consumidas = new ArrayList<>();
        final EstadoPedido destinoFinal = destino;
        Map<String, Object> r = tx.execute(st -> {
            Pedido p = repo.bloquear(id).orElseThrow(() -> noExiste(id));
            EstadoPedido origen = p.getEstado();
            verificarRol(origen, destinoFinal);
            if (origen == destinoFinal) return repetidoInterno(p, "SIN_CAMBIOS");
            if (c.version() != null && !c.version().equals(p.getVersion())) {
                throw ErrorNegocio.conflicto("CONFLICTO_VERSION", "El pedido cambió desde que lo abrió (versión " + c.version() + " → " + p.getVersion() + ")");
            }
            if (!origen.puedePasarA(destinoFinal)) {
                throw ErrorNegocio.conflicto("TRANSICION_INVALIDA", "No se permite " + origen + " → " + destinoFinal,
                        Map.of("permitidas", origen.siguientes().stream().map(Enum::name).toList()));
            }
            String motivo = c.motivo() == null || c.motivo().isBlank() ? null : c.motivo().trim();
            if (destinoFinal == EstadoPedido.CANCELADO && origen.conReservaActiva()) {
                for (ReservaStockService.Reserva res : stock.cerrarReservas(id, "LIBERADA", "Cancelación: " + (motivo == null ? "sin motivo" : motivo))) {
                    stock.liberar(res.sku(), res.sede(), res.cantidad());
                }
            }
            if (destinoFinal == EstadoPedido.DESPACHADO) {
                for (ReservaStockService.Reserva res : stock.cerrarReservas(id, "CONSUMIDA", "Despacho " + p.getCodigo())) {
                    stock.consumir(res.sku(), res.sede(), res.cantidad());
                    consumidas.add(res);
                }
            }
            p.cambiarEstado(destinoFinal, usuario);
            em.flush();
            historial.registrar(id, origen.name(), destinoFinal.name(), usuario, "BACKOFFICE", motivo);
            Map<String, Object> pl = payload(p, correo, usuario);
            pl.put("estadoAnterior", origen.name());
            pl.put("estadoNuevo", destinoFinal.name());
            pl.put("motivo", motivo);
            UUID evento = outbox.publicar(Outbox.Esquema.pedidos, "PedidoEstadoCambiado", "PEDIDO", id, pl, usuario);
            Map<String, Object> m = new LinkedHashMap<>();
            m.put("resultado", "APLICADO");
            m.put("estadoAnterior", origen.name());
            m.put("pedido", vistaBasica(p));
            m.put("eventoId", evento);
            m.put("instancia", instancia.nombre());
            return m;
        });
        // Fuera de la transacción: aviso de salida física al inventario legado (mejor esfuerzo).
        String codigo = r == null ? null : String.valueOf(((Map<?, ?>) r.get("pedido")).get("codigo"));
        for (ReservaStockService.Reserva res : consumidas) inventario.registrarSalida(res.sku(), res.sede(), res.cantidad(), codigo);
        return r;
    }

    private void verificarRol(EstadoPedido origen, EstadoPedido destino) {
        boolean permitido = switch (destino) {
            case EN_PREPARACION, DESPACHADO, ENTREGADO -> UsuarioActual.tiene("ALMACEN");
            case CANCELADO -> origen == EstadoPedido.PENDIENTE
                    ? UsuarioActual.tieneAlguno("COMERCIAL", "SUPERVISOR_VENTAS")
                    : UsuarioActual.tiene("SUPERVISOR_VENTAS");
            default -> false;
        };
        if (!permitido) throw new AccessDeniedException("Rol sin permiso para la transición " + origen + " → " + destino);
    }

    // ------------------------------------------------------------------ consultas (RF2.4, RF2.8)
    public Pagina<Map<String, Object>> listar(String q, String estado, String canal, Long clienteId, String sede, Integer pagina, Integer tamano) {
        int size = Pagina.tamanoSeguro(tamano, 20);
        int page = Pagina.paginaSegura(pagina);
        StringBuilder w = new StringBuilder(" WHERE 1=1");
        MapSqlParameterSource p = new MapSqlParameterSource();
        if (q != null && !q.isBlank()) { w.append(" AND (p.codigo ILIKE :q OR p.cliente_nombre ILIKE :q)"); p.addValue("q", "%" + q.trim() + "%"); }
        if (estado != null && !estado.isBlank()) { w.append(" AND p.estado = :estado"); p.addValue("estado", estado); }
        if (canal != null && !canal.isBlank()) { w.append(" AND p.canal = :canal"); p.addValue("canal", canal); }
        if (clienteId != null) { w.append(" AND p.cliente_id = :cliente"); p.addValue("cliente", clienteId); }
        if (sede != null && !sede.isBlank()) { w.append(" AND p.sede = :sede"); p.addValue("sede", sede); }
        Long total = jdbc.queryForObject("SELECT count(*) FROM pedidos.pedido p" + w, p, Long.class);
        p.addValue("lim", size).addValue("off", page * size);
        List<Map<String, Object>> items = jdbc.queryForList("SELECT p.id, p.codigo, p.cliente_id, p.cliente_nombre, p.canal, p.sede, p.estado, p.total, p.creado_en, p.creado_por, "
                + "p.confirmado_en, p.actualizado_en, p.version, (SELECT count(*) FROM pedidos.detalle_pedido d WHERE d.pedido_id = p.id) AS lineas FROM pedidos.pedido p"
                + w + " ORDER BY p.creado_en DESC, p.id DESC LIMIT :lim OFFSET :off", p);
        return new Pagina<>(items, page, size, total == null ? 0 : total);
    }

    @Transactional(readOnly = true)
    public Map<String, Object> detalle(long id) {
        Pedido p = repo.findById(id).orElseThrow(() -> noExiste(id));
        Map<String, Object> m = vistaBasica(p);
        Map<String, Disponibilidad> disp = stock.consultar(p.getDetalles().stream().map(DetallePedido::getSku).toList(), p.getSede());
        List<Map<String, Object>> lineas = new ArrayList<>();
        List<String> alertas = new ArrayList<>();
        for (DetallePedido d : p.getDetalles()) {
            Disponibilidad dd = disp.get(d.getSku());
            Map<String, Object> l = new LinkedHashMap<>();
            l.put("sku", d.getSku());
            l.put("descripcion", d.getDescripcion());
            l.put("unidad", d.getUnidad());
            l.put("cantidad", d.getCantidad());
            l.put("precioLista", d.getPrecioLista());
            l.put("precioUnitario", d.getPrecioUnitario());
            l.put("subtotal", d.getSubtotal());
            l.put("fisico", dd.fisico());
            l.put("reservado", dd.reservado());
            l.put("disponible", dd.disponible());
            l.put("indicador", dd.indicador());
            boolean alcanza = dd.disponible() >= d.getCantidad();
            l.put("alcanza", alcanza);
            if (p.getEstado() == EstadoPedido.PENDIENTE && !alcanza) {
                alertas.add(d.getSku() + ": solicitado " + d.getCantidad() + " " + d.getUnidad() + ", disponible " + Math.max(0, dd.disponible()));
            }
            lineas.add(l);
        }
        m.put("lineas", lineas);
        m.put("alertasDisponibilidad", alertas);
        m.put("transicionesPermitidas", p.getEstado().siguientes().stream().map(Enum::name).toList());
        m.put("reservas", stock.reservasDe(id));
        m.put("historial", historial.de(id));
        m.put("rechazos", jdbc.queryForList("SELECT id, operacion, motivo, usuario, detalle::text AS detalle, instancia, creado_en FROM pedidos.intento_rechazado WHERE pedido_id = :p ORDER BY id DESC LIMIT 20", Map.of("p", id)));
        m.put("eventos", jdbc.queryForList("SELECT id, tipo_evento, version_payload, estado, creado_en, publicado_en, reprocesos FROM pedidos.outbox_evento WHERE agregado_id = :a ORDER BY creado_en", Map.of("a", String.valueOf(id))));
        return m;
    }

    public Map<String, Object> disponibilidad(List<String> skus, String sede) {
        Map<String, Object> r = new LinkedHashMap<>();
        stock.consultar(skus, sede).forEach((sku, d) -> r.put(sku, Map.of("fisico", d.fisico(), "reservado", d.reservado(), "disponible", d.disponible(),
                "indicador", d.indicador(), "sincronizadoEn", d.sincronizadoEn() == null ? "" : d.sincronizadoEn().toString(), "fuente", d.fuente() == null ? "" : d.fuente())));
        return r;
    }

    public List<Map<String, Object>> buscarProductos(String q, String sede) {
        List<ProductoMaestro> productos = catalogo.buscar(q, 25);
        Map<String, Disponibilidad> disp = stock.consultar(productos.stream().map(ProductoMaestro::sku).toList(), sede);
        List<Map<String, Object>> r = new ArrayList<>();
        for (ProductoMaestro pm : productos) {
            Disponibilidad d = disp.get(pm.sku());
            Map<String, Object> m = new LinkedHashMap<>();
            m.put("sku", pm.sku());
            m.put("nombre", pm.nombre());
            m.put("presentacion", pm.presentacion());
            m.put("unidad", pm.unidad());
            m.put("categoria", pm.categoria());
            m.put("icono", pm.icono());
            m.put("precio", pm.precioVigente());
            m.put("fisico", d.fisico());
            m.put("reservado", d.reservado());
            m.put("disponible", d.disponible());
            m.put("indicador", d.indicador());
            r.add(m);
        }
        return r;
    }

    public Pagina<Map<String, Object>> stock(String q, String sede, Integer pagina, Integer tamano) {
        int size = Pagina.tamanoSeguro(tamano, 50);
        int page = Pagina.paginaSegura(pagina);
        MapSqlParameterSource p = new MapSqlParameterSource();
        StringBuilder w = new StringBuilder(" WHERE 1=1");
        if (sede != null && !sede.isBlank()) { w.append(" AND sede = :sede"); p.addValue("sede", sede); }
        if (q != null && !q.isBlank()) {
            List<String> skus = catalogo.buscar(q, 500).stream().map(ProductoMaestro::sku).toList();
            if (skus.isEmpty()) return new Pagina<>(List.of(), page, size, 0);
            w.append(" AND sku IN (:skus)");
            p.addValue("skus", skus);
        }
        Long total = jdbc.queryForObject("SELECT count(*) FROM pedidos.stock_producto" + w, p, Long.class);
        p.addValue("lim", size).addValue("off", page * size);
        List<Map<String, Object>> filas = jdbc.queryForList("SELECT sku, sede, fisico, reservado, fisico - reservado AS disponible, fisico_reportado, sincronizado_en, fuente, requiere_conciliacion "
                + "FROM pedidos.stock_producto" + w + " ORDER BY sku, sede LIMIT :lim OFFSET :off", p);
        Map<String, ProductoMaestro> nombres = catalogo.productos(filas.stream().map(f -> (String) f.get("sku")).collect(Collectors.toSet()));
        for (Map<String, Object> f : filas) {
            ProductoMaestro pm = nombres.get((String) f.get("sku"));
            f.put("nombre", pm == null ? "(sin maestro)" : pm.nombre());
            f.put("presentacion", pm == null ? "" : pm.presentacion());
            f.put("precio", pm == null ? null : pm.precioVigente());
        }
        return new Pagina<>(filas, page, size, total == null ? 0 : total);
    }

    public List<Map<String, Object>> rechazosRecientes(int limite) {
        return jdbc.queryForList("SELECT id, operacion, canal, cliente_id, pedido_id, usuario, motivo, detalle::text AS detalle, instancia, creado_en FROM pedidos.intento_rechazado ORDER BY id DESC LIMIT :l",
                Map.of("l", Math.min(Math.max(limite, 1), 200)));
    }

    // ------------------------------------------------------------------ utilidades
    private Map<String, Object> repetido(long id, String resultado) {
        return txLectura.execute(st -> repetidoInterno(repo.findById(id).orElseThrow(() -> noExiste(id)), resultado));
    }

    private Map<String, Object> repetidoInterno(Pedido p, String resultado) {
        Map<String, Object> r = new LinkedHashMap<>();
        r.put("resultado", resultado);
        r.put("mensaje", "La acción ya había sido aplicada: el pedido " + p.getCodigo() + " está " + p.getEstado() + ". No se repitió la reserva.");
        r.put("pedido", vistaBasica(p));
        r.put("instancia", instancia.nombre());
        return r;
    }

    Map<String, Object> vistaBasica(Pedido p) {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("id", p.getId());
        m.put("codigo", p.getCodigo());
        m.put("clienteId", p.getClienteId());
        m.put("clienteNombre", p.getClienteNombre());
        m.put("tipoCliente", p.getTipoCliente());
        m.put("canal", p.getCanal());
        m.put("sede", p.getSede());
        m.put("estado", p.getEstado().name());
        m.put("total", p.getTotal());
        m.put("descuentoPct", p.getDescuentoPct());
        m.put("observacion", p.getObservacion());
        m.put("stockVerificado", p.isStockVerificado());
        m.put("claveOperacion", p.getClaveOperacion());
        m.put("vencePagoEn", p.getVencePagoEn());
        m.put("creadoEn", p.getCreadoEn());
        m.put("creadoPor", p.getCreadoPor());
        m.put("confirmadoEn", p.getConfirmadoEn());
        m.put("actualizadoEn", p.getActualizadoEn());
        m.put("actualizadoPor", p.getActualizadoPor());
        m.put("version", p.getVersion());
        m.put("instancia", instancia.nombre());
        return m;
    }

    Map<String, Object> payload(Pedido p, String correo, String usuario) {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("pedidoId", p.getId());
        m.put("codigo", p.getCodigo());
        m.put("clienteId", p.getClienteId());
        m.put("clienteNombre", p.getClienteNombre());
        if (correo != null) m.put("correo", correo);
        m.put("tipoCliente", p.getTipoCliente());
        m.put("canal", p.getCanal());
        m.put("sede", p.getSede());
        m.put("total", p.getTotal());
        m.put("estado", p.getEstado().name());
        m.put("unidades", p.getDetalles().stream().mapToInt(DetallePedido::getCantidad).sum());
        m.put("items", p.getDetalles().stream().map(d -> Map.of("sku", d.getSku(), "cantidad", d.getCantidad(), "precio", d.getPrecioUnitario())).toList());
        m.put("fechaPedido", p.getCreadoEn());
        m.put("fechaEvento", OffsetDateTime.now());
        m.put("usuario", usuario);
        m.put("instancia", instancia.nombre());
        return m;
    }

    Map<String, Object> itemsPayload(Pedido p) {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("pedidoId", p.getId());
        m.put("codigo", p.getCodigo());
        m.put("sede", p.getSede());
        m.put("items", p.getDetalles().stream().map(d -> Map.of("sku", d.getSku(), "cantidad", d.getCantidad())).toList());
        m.put("vence", p.getVencePagoEn());
        m.put("fechaEvento", OffsetDateTime.now());
        return m;
    }

    Map<String, Object> faltante(String sku, String descripcion, int solicitado, String sede) {
        Disponibilidad d = stock.consultar(List.of(sku), sede).get(sku);
        Map<String, Object> f = new LinkedHashMap<>();
        f.put("sku", sku);
        f.put("descripcion", descripcion);
        f.put("solicitado", solicitado);
        f.put("fisico", d.fisico());
        f.put("reservado", d.reservado());
        f.put("disponible", Math.max(0, d.disponible()));
        return f;
    }

    static String resumenFaltantes(List<Map<String, Object>> faltantes) {
        return faltantes.stream().map(f -> f.get("sku") + " (solicitado " + f.get("solicitado") + ", disponible " + f.get("disponible") + ")")
                .collect(Collectors.joining("; "));
    }

    private DetallePedido detalle(ProductoMaestro pm, int cantidad, BigDecimal descuentoPct) {
        BigDecimal factor = BigDecimal.ONE.subtract((descuentoPct == null ? BigDecimal.ZERO : descuentoPct).movePointLeft(2));
        BigDecimal precio = pm.precioVigente().multiply(factor).setScale(2, RoundingMode.HALF_UP);
        return new DetallePedido(pm.sku(), pm.descripcionLinea(), pm.unidad(), cantidad, pm.precioVigente(), precio);
    }

    private Map<String, ProductoMaestro> productosHabilitados(Set<String> skus) {
        Map<String, ProductoMaestro> productos = catalogo.productos(skus);
        List<String> invalidos = skus.stream().filter(s -> !productos.containsKey(s) || !productos.get(s).activo()).toList();
        if (!invalidos.isEmpty()) throw ErrorNegocio.invalido("PRODUCTO_NO_HABILITADO", "Productos inexistentes o no habilitados: " + invalidos);
        return productos;
    }

    private static Map<String, Integer> unificar(List<LineaSolicitud> lineas) {
        Map<String, Integer> r = new LinkedHashMap<>();
        for (LineaSolicitud l : lineas) {
            if (l.cantidad() <= 0) throw ErrorNegocio.invalido("CANTIDAD_INVALIDA", "La cantidad de " + l.sku() + " debe ser mayor a cero");
            r.merge(l.sku().trim().toUpperCase(), l.cantidad(), Integer::sum);
        }
        return r;
    }

    long siguienteId() {
        Long id = jdbc.getJdbcTemplate().queryForObject("SELECT nextval('pedidos.pedido_id_seq')", Long.class);
        return id == null ? 0 : id;
    }

    String nuevoCodigo() {
        Long n = jdbc.getJdbcTemplate().queryForObject("SELECT nextval('pedidos.pedido_codigo_seq')", Long.class);
        return String.format("PED-%d-%06d", Year.now().getValue(), n);
    }

    static ErrorNegocio noExiste(long id) {
        return ErrorNegocio.noEncontrado("PEDIDO_NO_EXISTE", "No existe el pedido " + id);
    }

    static Set<String> ordenados(Set<String> s) {
        return new LinkedHashSet<>(s.stream().sorted().toList());
    }
}
