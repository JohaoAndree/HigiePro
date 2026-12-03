package com.higiepro.atencion.service;

import com.higiepro.atencion.api.ConsultaCasos;
import com.higiepro.atencion.domain.CasoAtencion;
import com.higiepro.atencion.domain.CasoRepositorio;
import com.higiepro.atencion.domain.EstadoCaso;
import com.higiepro.atencion.domain.ReclamoLibro;
import com.higiepro.atencion.domain.ReclamoLibroRepositorio;
import com.higiepro.clientes.api.ConsultaClientes;
import com.higiepro.clientes.api.ConsultaClientes.ClienteResumen;
import com.higiepro.comun.ErrorNegocio;
import com.higiepro.comun.Instancia;
import com.higiepro.comun.Outbox;
import com.higiepro.comun.Pagina;
import com.higiepro.pedidos.api.GestionPedidos;
import com.higiepro.pedidos.api.GestionPedidos.PedidoResumen;
import com.higiepro.seguridad.UsuarioActual;
import jakarta.persistence.EntityManager;
import jakarta.validation.Valid;
import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;
import org.springframework.jdbc.core.namedparam.MapSqlParameterSource;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionTemplate;

import java.math.BigDecimal;
import java.time.OffsetDateTime;
import java.time.Year;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/** Casos de uso de Atención al Cliente (P-04): RF3.1–RF3.10 y Libro de Reclamaciones (RES-02). */
@Service
public class GestionCasosService implements ConsultaCasos {

    public record ItemDevolucion(@NotBlank String sku, @Min(1) int cantidad, @Size(max = 200) String motivo) {}

    public record SolicitudCaso(@NotBlank(message = "Seleccione el tipo de caso") String tipoCaso,
                                @NotNull(message = "Seleccione el cliente") Long clienteId,
                                Long pedidoId,
                                @NotBlank(message = "Seleccione el motivo") String motivoCodigo,
                                @NotBlank(message = "Describa el caso") @Size(max = 2000) String descripcion,
                                @Pattern(regexp = "ALTA|MEDIA|BAJA") String prioridad,
                                @Pattern(regexp = "WEB|BACKOFFICE|TELEFONO") String canal,
                                @Valid List<ItemDevolucion> items,
                                @Pattern(regexp = "RECLAMO|QUEJA") String tipoRegistro,
                                @Size(max = 1000) String pedidoConsumidor,
                                @DecimalMin("0.00") BigDecimal montoReclamado) {}

    public record Asignacion(@NotBlank String responsable, @NotNull Integer version) {}

    public record Respuesta(@NotBlank(message = "Escriba la respuesta o solución") @Size(max = 2000) String descripcion, @NotNull Integer version) {}

    public record CambioEstadoCaso(@NotBlank String estado, @Size(max = 500) String observacion, @NotNull Integer version) {}

    public record Cierre(@NotBlank(message = "Indique el resultado final") @Size(max = 500) String resultado, @Size(max = 500) String observacion,
                         @NotNull Integer version) {}

    public record NuevoMotivo(@NotBlank @Pattern(regexp = "CONSULTA|RECLAMO|INCIDENCIA|DEVOLUCION") String tipoCaso,
                              @NotBlank @Pattern(regexp = "^[A-Z0-9_]{3,40}$", message = "Use MAYÚSCULAS, dígitos y _") String codigo,
                              @NotBlank @Size(max = 150) String descripcion) {}

    private final CasoRepositorio repo;
    private final ReclamoLibroRepositorio reclamoRepo;
    private final EntityManager em;
    private final NamedParameterJdbcTemplate jdbc;
    private final ConsultaClientes clientes;
    private final GestionPedidos pedidos;
    private final Outbox outbox;
    private final Instancia instancia;
    private final TransactionTemplate tx;
    private final TransactionTemplate txLectura;

    public GestionCasosService(CasoRepositorio repo, ReclamoLibroRepositorio reclamoRepo, EntityManager em,
                               NamedParameterJdbcTemplate jdbc, ConsultaClientes clientes, GestionPedidos pedidos,
                               Outbox outbox, Instancia instancia, PlatformTransactionManager tm) {
        this.repo = repo;
        this.reclamoRepo = reclamoRepo;
        this.em = em;
        this.jdbc = jdbc;
        this.clientes = clientes;
        this.pedidos = pedidos;
        this.outbox = outbox;
        this.instancia = instancia;
        this.tx = new TransactionTemplate(tm);
        this.txLectura = new TransactionTemplate(tm);
        this.txLectura.setReadOnly(true);
    }

    public record SolicitudLibroPublico(Long clienteId, String nombreConsumidor, String correoConsumidor,
                                        String tipoRegistro, Long pedidoId, String motivoCodigo,
                                        String detalle, String pedidoConsumidor, BigDecimal montoReclamado) {}

    // ------------------------------------------------------------------ RF3.1 – RF3.4
    public Map<String, Object> registrar(SolicitudCaso s, String canalPorDefecto) {
        String usuario = UsuarioActual.nombre();
        Map<String, Object> tipo = jdbc.queryForList("SELECT codigo, prefijo, requiere_pedido, activo FROM atencion.catalogo_tipo_caso WHERE codigo = :t",
                Map.of("t", s.tipoCaso())).stream().findFirst().orElseThrow(() -> ErrorNegocio.invalido("TIPO_CASO_INVALIDO", "Tipo de caso desconocido: " + s.tipoCaso()));
        if (!Boolean.TRUE.equals(tipo.get("activo"))) throw ErrorNegocio.invalido("TIPO_CASO_INACTIVO", "El tipo de caso está desactivado");
        String motivoDescripcion = jdbc.queryForList("SELECT descripcion FROM atencion.catalogo_motivo WHERE tipo_caso = :t AND codigo = :c AND activo",
                        Map.of("t", s.tipoCaso(), "c", s.motivoCodigo()), String.class).stream().findFirst()
                .orElseThrow(() -> ErrorNegocio.invalido("MOTIVO_INVALIDO", "Motivo no habilitado para " + s.tipoCaso() + ": " + s.motivoCodigo()));
        ClienteResumen cliente = clientes.obtener(s.clienteId())
                .orElseThrow(() -> ErrorNegocio.invalido("CLIENTE_NO_EXISTE", "El cliente " + s.clienteId() + " no está registrado"));
        boolean requierePedido = Boolean.TRUE.equals(tipo.get("requiere_pedido"));
        if (requierePedido && s.pedidoId() == null) throw ErrorNegocio.invalido("PEDIDO_REQUERIDO", "Un caso de tipo " + s.tipoCaso() + " requiere el pedido relacionado");
        PedidoResumen pedido = null;
        if (s.pedidoId() != null) {
            // ESC-ATC-07: validación síncrona con Pedidos (existencia y pertenencia al cliente).
            pedido = pedidos.obtenerDetalle(s.pedidoId())
                    .orElseThrow(() -> ErrorNegocio.conflicto("PEDIDO_NO_EXISTE", "El pedido " + s.pedidoId() + " no existe"));
            if (pedido.clienteId() != cliente.id()) {
                throw ErrorNegocio.conflicto("PEDIDO_DE_OTRO_CLIENTE", "El pedido " + pedido.codigo() + " no pertenece al cliente " + cliente.codigo());
            }
        }
        if ("DEVOLUCION".equals(s.tipoCaso())) validarDevolucion(s, pedido);
        return registrarInterno(s, canalPorDefecto, usuario, tipo, motivoDescripcion, cliente.id(), cliente.razonSocial(), cliente.correo(), pedido);
    }

    /** Registro público del Libro de Reclamaciones (RES-02, Ley N.° 29571): admite consumidores autenticados y anónimos. */
    public Map<String, Object> registrarReclamoPublico(SolicitudLibroPublico s) {
        String usuario = UsuarioActual.nombre();
        Map<String, Object> tipo = jdbc.queryForList("SELECT codigo, prefijo, requiere_pedido, activo FROM atencion.catalogo_tipo_caso WHERE codigo = 'RECLAMO'",
                Map.of()).stream().findFirst().orElseThrow(() -> ErrorNegocio.invalido("TIPO_CASO_INVALIDO", "Tipo de caso RECLAMO no configurado"));
        String motivoDescripcion = jdbc.queryForList("SELECT descripcion FROM atencion.catalogo_motivo WHERE tipo_caso = 'RECLAMO' AND codigo = :c AND activo",
                        Map.of("c", s.motivoCodigo()), String.class).stream().findFirst()
                .orElseThrow(() -> ErrorNegocio.invalido("MOTIVO_INVALIDO", "Motivo no habilitado para RECLAMO: " + s.motivoCodigo()));

        long clienteId;
        String clienteNombre;
        String correo;
        if (s.clienteId() != null) {
            ClienteResumen cli = clientes.obtener(s.clienteId())
                    .orElseThrow(() -> ErrorNegocio.invalido("CLIENTE_NO_EXISTE", "El cliente " + s.clienteId() + " no está registrado"));
            clienteId = cli.id();
            clienteNombre = cli.razonSocial();
            correo = cli.correo();
        } else {
            if (s.nombreConsumidor() == null || s.nombreConsumidor().isBlank()) {
                throw ErrorNegocio.invalido("NOMBRE_REQUERIDO", "Indique su nombre completo para registrar el reclamo");
            }
            if (s.correoConsumidor() == null || s.correoConsumidor().isBlank()) {
                throw ErrorNegocio.invalido("CORREO_REQUERIDO", "Indique un correo electrónico para enviar la constancia del reclamo");
            }
            clienteId = 0L;
            clienteNombre = s.nombreConsumidor().trim();
            correo = s.correoConsumidor().trim().toLowerCase();
        }
        PedidoResumen pedido = null;
        if (s.pedidoId() != null) {
            pedido = pedidos.obtenerDetalle(s.pedidoId())
                    .orElseThrow(() -> ErrorNegocio.conflicto("PEDIDO_NO_EXISTE", "El pedido " + s.pedidoId() + " no existe"));
            if (clienteId > 0 && pedido.clienteId() != clienteId) {
                throw ErrorNegocio.conflicto("PEDIDO_DE_OTRO_CLIENTE", "El pedido " + pedido.codigo() + " no pertenece al cliente");
            }
        }
        SolicitudCaso caso = new SolicitudCaso("RECLAMO", clienteId, s.pedidoId(), s.motivoCodigo(), s.detalle(),
                "ALTA", "WEB", null, s.tipoRegistro(), s.pedidoConsumidor(), s.montoReclamado());
        return registrarInterno(caso, "WEB", usuario, tipo, motivoDescripcion, clienteId, clienteNombre, correo, pedido);
    }

    private Map<String, Object> registrarInterno(SolicitudCaso s, String canalPorDefecto, String usuario,
                                                 Map<String, Object> tipo, String motivoDescripcion,
                                                 long clienteId, String clienteNombre, String correo, PedidoResumen pedido) {
        Long casoId = tx.execute(st -> {
            long id = siguiente("atencion.caso_id_seq");
            String codigo = String.format("%s-%d-%06d", tipo.get("prefijo"), Year.now().getValue(), siguiente("atencion.caso_codigo_seq"));
            String canal = s.canal() == null ? canalPorDefecto : s.canal();
            CasoAtencion c = new CasoAtencion(id, codigo, s.tipoCaso(), clienteId, clienteNombre, pedido == null ? null : pedido.id(),
                    pedido == null ? null : pedido.codigo(), canal, s.motivoCodigo(), motivoDescripcion, s.descripcion().trim(),
                    s.prioridad() == null ? "MEDIA" : s.prioridad(), usuario);
            em.persist(c);
            em.flush();
            String codigoLibro = null;
            if ("RECLAMO".equals(s.tipoCaso())) {
                long correlativo = siguiente("atencion.reclamo_libro_correlativo_seq");
                int anio = Year.now().getValue();
                codigoLibro = String.format("LR-%d-%06d", anio, correlativo);
                ReclamoLibro rl = new ReclamoLibro(id, anio, correlativo, codigoLibro,
                        s.tipoRegistro() == null ? "RECLAMO" : s.tipoRegistro(),
                        s.descripcion().trim(), s.pedidoConsumidor(), s.montoReclamado());
                reclamoRepo.saveAndFlush(rl);
            }
            if (s.items() != null) {
                for (ItemDevolucion it : s.items()) {
                    jdbc.update("INSERT INTO atencion.detalle_devolucion (caso_id, sku, cantidad_solicitada, motivo) VALUES (:c, :s, :q, :m)",
                            new MapSqlParameterSource("c", id).addValue("s", it.sku()).addValue("q", it.cantidad()).addValue("m", it.motivo()));
                }
            }
            historial(id, null, EstadoCaso.REGISTRADO.name(), "Registro" + (codigoLibro != null ? " en el Libro de Reclamaciones " + codigoLibro : ""), null, usuario, canal);
            Map<String, Object> ev = payload(c, correo, usuario);
            ev.put("codigoLibro", codigoLibro);
            ev.put("fechaEvento", c.getFechaRegistro());
            outbox.publicar(Outbox.Esquema.atencion, "CasoRegistrado", "CASO", id, ev, usuario);
            return id;
        });
        return detalle(casoId);
    }

    private void validarDevolucion(SolicitudCaso s, PedidoResumen pedido) {
        if (s.items() == null || s.items().isEmpty()) throw ErrorNegocio.invalido("ITEMS_REQUERIDOS", "Indique los productos y cantidades a devolver");
        for (ItemDevolucion it : s.items()) {
            GestionPedidos.Linea linea = pedido.lineas().stream().filter(l -> l.sku().equals(it.sku())).findFirst()
                    .orElseThrow(() -> ErrorNegocio.conflicto("PRODUCTO_NO_EN_PEDIDO", "El producto " + it.sku() + " no está en el pedido " + pedido.codigo()));
            if (it.cantidad() > linea.cantidad()) {
                throw ErrorNegocio.conflicto("CANTIDAD_EXCEDE", "No se puede devolver " + it.cantidad() + " de " + it.sku() + ": el pedido tiene " + linea.cantidad());
            }
        }
    }

    // ------------------------------------------------------------------ RF3.6 (asignar → EN_EVALUACION)
    public Map<String, Object> asignar(long id, Asignacion a) {
        String correo = correoDeCaso(id);
        tx.executeWithoutResult(st -> {
            CasoAtencion c = cargarConVersion(id, a.version());
            String usuario = UsuarioActual.nombre();
            EstadoCaso antes = c.getEstado();
            if (antes == EstadoCaso.CERRADO) throw ErrorNegocio.conflicto("CASO_CERRADO", "El caso " + c.getCodigoCaso() + " está cerrado");
            c.asignar(a.responsable().trim());
            if (antes == EstadoCaso.REGISTRADO) c.pasarA(EstadoCaso.EN_EVALUACION);
            em.flush();
            historial(id, antes.name(), c.getEstado().name(), antes == c.getEstado() ? "Reasignado a " + a.responsable() : "Asignado a " + a.responsable(),
                    a.responsable(), usuario, "BACKOFFICE");
            if (antes != c.getEstado()) publicarCambio(c, antes, correo, usuario);
        });
        return detalle(id);
    }

    // ------------------------------------------------------------------ RF3.7
    public Map<String, Object> responder(long id, Respuesta r) {
        String correo = correoDeCaso(id);
        tx.executeWithoutResult(st -> {
            CasoAtencion c = cargarConVersion(id, r.version());
            String usuario = UsuarioActual.nombre();
            EstadoCaso antes = c.getEstado();
            if (antes != EstadoCaso.EN_EVALUACION && antes != EstadoCaso.CON_RESPUESTA) {
                throw ErrorNegocio.conflicto("TRANSICION_INVALIDA", "Para responder, el caso debe estar EN_EVALUACION (asígnelo primero); está " + antes);
            }
            jdbc.update("INSERT INTO atencion.respuesta_caso (caso_id, descripcion_solucion, usuario) VALUES (:c, :d, :u)",
                    new MapSqlParameterSource("c", id).addValue("d", r.descripcion().trim()).addValue("u", usuario));
            if (antes == EstadoCaso.EN_EVALUACION) {
                c.pasarA(EstadoCaso.CON_RESPUESTA);
            } else {
                c.asignar(c.getResponsable());
            }
            em.flush();
            historial(id, antes.name(), c.getEstado().name(), "Respuesta registrada", c.getResponsable(), usuario, "BACKOFFICE");
            Map<String, Object> ev = payload(c, correo, usuario);
            ev.put("respuesta", r.descripcion().trim());
            ev.put("fechaEvento", OffsetDateTime.now());
            outbox.publicar(Outbox.Esquema.atencion, "RespuestaRegistrada", "CASO", id, ev, usuario);
            if (antes != c.getEstado()) publicarCambio(c, antes, correo, usuario);
        });
        return detalle(id);
    }

    // ------------------------------------------------------------------ RF3.6 (reabrir u otras transiciones permitidas)
    public Map<String, Object> cambiarEstado(long id, CambioEstadoCaso ce) {
        EstadoCaso destino;
        try {
            destino = EstadoCaso.valueOf(ce.estado());
        } catch (IllegalArgumentException e) {
            throw ErrorNegocio.invalido("ESTADO_DESCONOCIDO", "Estado desconocido: " + ce.estado());
        }
        if (destino == EstadoCaso.CERRADO) throw ErrorNegocio.invalido("USE_CIERRE", "Para cerrar use la acción Cerrar caso (requiere supervisor)");
        if (destino == EstadoCaso.CON_RESPUESTA) throw ErrorNegocio.invalido("USE_RESPUESTA", "Registre una respuesta para pasar a CON_RESPUESTA");
        String correo = correoDeCaso(id);
        tx.executeWithoutResult(st -> {
            CasoAtencion c = cargarConVersion(id, ce.version());
            EstadoCaso antes = c.getEstado();
            if (antes == destino) return;
            if (!antes.puedePasarA(destino)) {
                throw ErrorNegocio.conflicto("TRANSICION_INVALIDA", "No se permite " + antes + " → " + destino, Map.of("permitidas", antes.siguientes().stream().map(Enum::name).toList()));
            }
            String usuario = UsuarioActual.nombre();
            c.pasarA(destino);
            em.flush();
            historial(id, antes.name(), destino.name(), ce.observacion(), c.getResponsable(), usuario, "BACKOFFICE");
            publicarCambio(c, antes, correo, usuario);
        });
        return detalle(id);
    }

    // ------------------------------------------------------------------ RF3.10 (ESC-ATC-06)
    public Map<String, Object> cerrar(long id, Cierre ci) {
        String correo = correoDeCaso(id);
        tx.executeWithoutResult(st -> {
            CasoAtencion c = cargarConVersion(id, ci.version());
            Long respuestas = jdbc.queryForObject("SELECT count(*) FROM atencion.respuesta_caso WHERE caso_id = :c", Map.of("c", id), Long.class);
            EstadoCaso antes = c.getEstado();
            try {
                c.cerrar(UsuarioActual.nombre(), ci.resultado().trim(), respuestas == null ? 0 : respuestas);
            } catch (IllegalStateException e) {
                if ("SIN_RESPUESTA".equals(e.getMessage())) {
                    throw ErrorNegocio.conflicto("SIN_RESPUESTA", "No se puede cerrar " + c.getCodigoCaso() + ": primero registre una respuesta o solución (ESC-ATC-06).");
                }
                throw ErrorNegocio.conflicto("TRANSICION_INVALIDA", "Solo se cierra un caso CON_RESPUESTA; " + c.getCodigoCaso() + " está " + antes);
            }
            em.flush();
            String usuario = UsuarioActual.nombre();
            historial(id, antes.name(), EstadoCaso.CERRADO.name(), "Cierre: " + ci.resultado().trim() + (ci.observacion() == null ? "" : " — " + ci.observacion()),
                    c.getResponsable(), usuario, "BACKOFFICE");
            publicarCambio(c, antes, correo, usuario);
        });
        return detalle(id);
    }

    // ------------------------------------------------------------------ RF3.5, RF3.8, RF3.9
    public Pagina<Map<String, Object>> listar(String q, String tipo, String estado, String prioridad, Long clienteId, Long pedidoId,
                                              Integer pagina, Integer tamano) {
        int size = Pagina.tamanoSeguro(tamano, 15);
        int page = Pagina.paginaSegura(pagina);
        StringBuilder w = new StringBuilder(" WHERE 1=1");
        MapSqlParameterSource p = new MapSqlParameterSource();
        if (q != null && !q.isBlank()) {
            w.append(" AND (c.codigo_caso ILIKE :q OR c.cliente_nombre ILIKE :q OR c.pedido_codigo ILIKE :q OR l.codigo ILIKE :q)");
            p.addValue("q", "%" + q.trim() + "%");
        }
        if (tipo != null && !tipo.isBlank()) { w.append(" AND c.tipo_caso = :tipo"); p.addValue("tipo", tipo); }
        if (estado != null && !estado.isBlank()) { w.append(" AND c.estado = :estado"); p.addValue("estado", estado); }
        if (prioridad != null && !prioridad.isBlank()) { w.append(" AND c.prioridad = :prio"); p.addValue("prio", prioridad); }
        if (clienteId != null) { w.append(" AND c.cliente_id = :cli"); p.addValue("cli", clienteId); }
        if (pedidoId != null) { w.append(" AND c.pedido_id = :ped"); p.addValue("ped", pedidoId); }
        String desde = " FROM atencion.caso_atencion c LEFT JOIN atencion.reclamo_libro l ON l.caso_id = c.id";
        Long total = jdbc.queryForObject("SELECT count(*)" + desde + w, p, Long.class);
        p.addValue("lim", size).addValue("off", page * size);
        List<Map<String, Object>> items = jdbc.queryForList("SELECT c.id, c.codigo_caso, l.codigo AS codigo_libro, c.tipo_caso, c.cliente_id, c.cliente_nombre, c.pedido_id, c.pedido_codigo, "
                + "c.motivo_descripcion, c.estado, c.prioridad, c.responsable, c.canal_origen, c.fecha_registro, c.actualizado_en, c.version"
                + desde + w + " ORDER BY c.fecha_registro DESC, c.id DESC LIMIT :lim OFFSET :off", p);
        return new Pagina<>(items, page, size, total == null ? 0 : total);
    }

    @Transactional(readOnly = true)
    public Map<String, Object> detalle(long id) {
        CasoAtencion c = repo.findById(id).orElseThrow(() -> ErrorNegocio.noEncontrado("CASO_NO_EXISTE", "No existe el caso " + id));
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("id", c.getId());
        m.put("codigoCaso", c.getCodigoCaso());
        m.put("tipoCaso", c.getTipoCaso());
        m.put("clienteId", c.getClienteId());
        m.put("clienteNombre", c.getClienteNombre());
        m.put("pedidoId", c.getPedidoId());
        m.put("pedidoCodigo", c.getPedidoCodigo());
        m.put("canalOrigen", c.getCanalOrigen());
        m.put("motivoCodigo", c.getMotivoCodigo());
        m.put("motivoDescripcion", c.getMotivoDescripcion());
        m.put("descripcion", c.getDescripcion());
        m.put("estado", c.getEstado().name());
        m.put("prioridad", c.getPrioridad());
        m.put("responsable", c.getResponsable());
        m.put("registradoPor", c.getRegistradoPor());
        m.put("fechaRegistro", c.getFechaRegistro());
        m.put("actualizadoEn", c.getActualizadoEn());
        m.put("cerradoEn", c.getCerradoEn());
        m.put("cerradoPor", c.getCerradoPor());
        m.put("resultadoCierre", c.getResultadoCierre());
        m.put("version", c.getVersion());
        m.put("transicionesPermitidas", c.getEstado().siguientes().stream().map(Enum::name).toList());
        Map<String, Object> p = Map.of("c", id);
        m.put("libro", jdbc.queryForList("SELECT codigo, periodo_anual, correlativo_anual, tipo_registro, pedido_consumidor, monto_reclamado, creado_en, version FROM atencion.reclamo_libro WHERE caso_id = :c", p)
                .stream().findFirst().orElse(null));
        m.put("respuestas", jdbc.queryForList("SELECT id, descripcion_solucion, usuario, fecha_hora FROM atencion.respuesta_caso WHERE caso_id = :c ORDER BY fecha_hora, id", p));
        m.put("historial", jdbc.queryForList("SELECT id, estado_anterior, estado_nuevo, observacion, responsable, usuario, canal, instancia, fecha_hora FROM atencion.bitacora_reclamo WHERE caso_id = :c ORDER BY fecha_hora, id", p));
        m.put("items", jdbc.queryForList("SELECT sku, cantidad_solicitada, motivo FROM atencion.detalle_devolucion WHERE caso_id = :c ORDER BY id", p));
        m.put("eventos", jdbc.queryForList("SELECT id, tipo_evento, version_payload, estado, creado_en, publicado_en FROM atencion.outbox_evento WHERE agregado_id = :a ORDER BY creado_en", Map.of("a", String.valueOf(id))));
        m.put("instancia", instancia.nombre());
        return m;
    }

    // ------------------------------------------------------------------ catálogos (ESC-ATC-10)
    public List<Map<String, Object>> motivos(String tipo, boolean incluirInactivos) {
        MapSqlParameterSource p = new MapSqlParameterSource();
        String w = incluirInactivos ? " WHERE 1=1" : " WHERE activo";
        if (tipo != null && !tipo.isBlank()) { w += " AND tipo_caso = :t"; p.addValue("t", tipo); }
        return jdbc.queryForList("SELECT id, tipo_caso, codigo, descripcion, activo, creado_por, creado_en FROM atencion.catalogo_motivo" + w + " ORDER BY tipo_caso, descripcion", p);
    }

    public List<Map<String, Object>> tipos() {
        return jdbc.queryForList("SELECT codigo, descripcion, prefijo, requiere_pedido, activo FROM atencion.catalogo_tipo_caso ORDER BY codigo", Map.of());
    }

    @Transactional
    public Map<String, Object> agregarMotivo(NuevoMotivo n) {
        return jdbc.queryForMap("INSERT INTO atencion.catalogo_motivo (tipo_caso, codigo, descripcion, creado_por) VALUES (:t, :c, :d, :u) "
                        + "ON CONFLICT (tipo_caso, codigo) DO UPDATE SET descripcion = EXCLUDED.descripcion, activo = true RETURNING id, tipo_caso, codigo, descripcion, activo, creado_por, creado_en",
                new MapSqlParameterSource("t", n.tipoCaso()).addValue("c", n.codigo()).addValue("d", n.descripcion().trim()).addValue("u", UsuarioActual.nombre()));
    }

    @Transactional
    public Map<String, Object> activarMotivo(long id, boolean activo) {
        return jdbc.queryForMap("UPDATE atencion.catalogo_motivo SET activo = :a WHERE id = :id RETURNING id, tipo_caso, codigo, descripcion, activo",
                Map.of("a", activo, "id", id));
    }

    // ------------------------------------------------------------------ ConsultaCasos (api)
    @Override
    public List<CasoRegistrado> casosRegistrados(OffsetDateTime desde, OffsetDateTime hasta) {
        return jdbc.query("SELECT id, codigo_caso, tipo_caso, estado, motivo_codigo, fecha_registro FROM atencion.caso_atencion WHERE fecha_registro >= :d AND fecha_registro < :h ORDER BY fecha_registro",
                Map.of("d", desde, "h", hasta), (rs, i) -> new CasoRegistrado(rs.getLong(1), rs.getString(2), rs.getString(3), rs.getString(4), rs.getString(5),
                        rs.getObject(6, OffsetDateTime.class)));
    }

    // ------------------------------------------------------------------ utilidades
    private CasoAtencion cargarConVersion(long id, Integer version) {
        CasoAtencion c = repo.findById(id).orElseThrow(() -> ErrorNegocio.noEncontrado("CASO_NO_EXISTE", "No existe el caso " + id));
        if (!c.getVersion().equals(version)) {
            throw ErrorNegocio.conflicto("CONFLICTO_VERSION", "Otro usuario actualizó el caso " + c.getCodigoCaso() + " (versión " + version + " → " + c.getVersion()
                    + ", estado actual " + c.getEstado() + "). Sus cambios no se aplicaron; recargue.", Map.of("versionLeida", version, "versionActual", c.getVersion(),
                    "estadoActual", c.getEstado().name()));
        }
        return c;
    }

    private String correoDeCaso(long id) {
        Long clienteId = txLectura.execute(st -> repo.findById(id).orElseThrow(() -> ErrorNegocio.noEncontrado("CASO_NO_EXISTE", "No existe el caso " + id)).getClienteId());
        if (clienteId == null || clienteId <= 0) return null;
        return clientes.obtener(clienteId).map(ClienteResumen::correo).orElse(null);
    }

    private void publicarCambio(CasoAtencion c, EstadoCaso antes, String correo, String usuario) {
        Map<String, Object> ev = payload(c, correo, usuario);
        ev.put("estadoAnterior", antes.name());
        ev.put("estadoNuevo", c.getEstado().name());
        ev.put("fechaEvento", OffsetDateTime.now());
        outbox.publicar(Outbox.Esquema.atencion, "CasoEstadoCambiado", "CASO", c.getId(), ev, usuario);
    }

    private Map<String, Object> payload(CasoAtencion c, String correo, String usuario) {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("casoId", c.getId());
        m.put("codigoCaso", c.getCodigoCaso());
        m.put("clienteId", c.getClienteId());
        m.put("clienteNombre", c.getClienteNombre());
        if (correo != null) m.put("correo", correo);
        m.put("tipoCaso", c.getTipoCaso());
        m.put("motivo", c.getMotivoCodigo());
        m.put("motivoDescripcion", c.getMotivoDescripcion());
        m.put("estado", c.getEstado().name());
        m.put("pedidoId", c.getPedidoId());
        m.put("pedidoCodigo", c.getPedidoCodigo());
        m.put("fechaRegistro", c.getFechaRegistro());
        m.put("responsable", c.getResponsable());
        m.put("usuario", usuario);
        m.put("instancia", instancia.nombre());
        m.put("eventoLocalId", UUID.randomUUID().toString());
        return m;
    }

    private void historial(long casoId, String anterior, String nuevo, String observacion, String responsable, String usuario, String canal) {
        jdbc.update("INSERT INTO atencion.bitacora_reclamo (caso_id, estado_anterior, estado_nuevo, observacion, responsable, usuario, canal, instancia) "
                        + "VALUES (:c, :a, :n, :o, :r, :u, :canal, :i)",
                new MapSqlParameterSource("c", casoId).addValue("a", anterior).addValue("n", nuevo).addValue("o", observacion)
                        .addValue("r", responsable).addValue("u", usuario).addValue("canal", canal).addValue("i", instancia.nombre()));
    }

    private long siguiente(String secuencia) {
        Long v = jdbc.getJdbcTemplate().queryForObject("SELECT nextval('" + secuencia + "')", Long.class);
        return v == null ? 0 : v;
    }
}
