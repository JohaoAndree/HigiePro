package com.higiepro.clientes.service;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.higiepro.clientes.api.ConsultaClientes;
import com.higiepro.clientes.domain.Cliente;
import com.higiepro.clientes.domain.ClienteRepositorio;
import com.higiepro.comun.ErrorNegocio;
import com.higiepro.comun.Instancia;
import com.higiepro.comun.Outbox;
import com.higiepro.comun.Pagina;
import com.higiepro.seguridad.UsuarioActual;
import jakarta.persistence.EntityManager;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;
import org.springframework.jdbc.core.namedparam.MapSqlParameterSource;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;

/** Casos de uso del CRM: registrar, actualizar (versión), estado, ficha 360°, contactos, interacciones y búsqueda. */
@Service
public class GestionClientesService implements ConsultaClientes {

    public record ContactoInicial(@NotBlank @Size(max = 150) String nombre, @Size(max = 100) String cargo,
                                  @Pattern(regexp = "^$|^\\+?[0-9 ]{7,20}$", message = "Teléfono inválido") String telefono,
                                  @Email String correo) {}

    public record SolicitudCliente(
            @NotBlank(message = "Seleccione B2B o B2C") @Pattern(regexp = "B2B|B2C") String tipoCliente,
            @NotBlank(message = "Seleccione el tipo de documento") @Pattern(regexp = "RUC|DNI|CE") String tipoDocumento,
            @NotBlank(message = "El documento es obligatorio") @Pattern(regexp = "^[0-9]{8,12}$", message = "Solo dígitos (DNI 8, RUC 11)") String numeroDocumento,
            @NotBlank(message = "La razón social o nombre es obligatorio") @Size(max = 200) String razonSocial,
            @Size(max = 200) String nombreComercial,
            @NotBlank(message = "El teléfono es obligatorio") @Pattern(regexp = "^\\+?[0-9 ]{7,20}$", message = "Teléfono inválido") String telefono,
            @NotBlank(message = "El correo es obligatorio") @Email(message = "Correo inválido") String correo,
            @NotBlank(message = "La dirección es obligatoria") @Size(max = 250) String direccion,
            @NotBlank(message = "Seleccione la sede") @Pattern(regexp = "LIMA|AREQUIPA") String ciudad,
            Boolean aceptaPromociones,
            @Valid ContactoInicial contacto) {}

    public record ActualizacionCliente(
            @NotNull(message = "Falta la versión leída") Integer version,
            @NotBlank @Size(max = 200) String razonSocial,
            @Size(max = 200) String nombreComercial,
            @NotBlank @Pattern(regexp = "^\\+?[0-9 ]{7,20}$", message = "Teléfono inválido") String telefono,
            @NotBlank @Email(message = "Correo inválido") String correo,
            @NotBlank @Size(max = 250) String direccion,
            @NotBlank @Pattern(regexp = "LIMA|AREQUIPA") String ciudad) {}

    public record CambioEstado(@NotNull Integer version, @NotBlank @Pattern(regexp = "ACTIVO|INACTIVO") String estado,
                               @Size(max = 300) String motivo) {}

    public record NuevaInteraccion(@NotBlank @Pattern(regexp = "LLAMADA|CORREO|REUNION|VISITA|WHATSAPP") String tipo,
                                   @NotBlank @Size(max = 1000) String descripcion) {}

    private final ClienteRepositorio repo;
    private final EntityManager em;
    private final NamedParameterJdbcTemplate jdbc;
    private final Outbox outbox;
    private final ObjectMapper om;
    private final Instancia instancia;

    public GestionClientesService(ClienteRepositorio repo, EntityManager em, NamedParameterJdbcTemplate jdbc, Outbox outbox,
                                  ObjectMapper om, Instancia instancia) {
        this.repo = repo;
        this.em = em;
        this.jdbc = jdbc;
        this.outbox = outbox;
        this.om = om;
        this.instancia = instancia;
    }

    // ------------------------------------------------------------------ RF1.1
    @Transactional
    public Map<String, Object> registrar(SolicitudCliente s) {
        validarDocumento(s.tipoCliente(), s.tipoDocumento(), s.numeroDocumento());
        Optional<Cliente> existente = repo.findByTipoDocumentoAndNumeroDocumento(s.tipoDocumento(), s.numeroDocumento());
        if (existente.isPresent()) {
            Cliente c = existente.get();
            throw ErrorNegocio.conflicto("CLIENTE_DUPLICADO", "Ya existe un cliente con " + s.tipoDocumento() + " " + s.numeroDocumento()
                    + ": " + c.getCodigo() + " · " + c.getRazonSocial(), Map.of("clienteId", c.getId(), "codigo", c.getCodigo()));
        }
        String usuario = UsuarioActual.nombre();
        Long id = jdbc.getJdbcTemplate().queryForObject("SELECT nextval('crm.cliente_id_seq')", Long.class);
        String codigo = String.format("CLI-%06d", id);
        Cliente c = new Cliente(id, codigo, s.tipoCliente(), s.tipoDocumento(), s.numeroDocumento().trim(), s.razonSocial().trim(),
                vacioANulo(s.nombreComercial()), s.telefono().trim(), s.correo().trim().toLowerCase(), s.direccion().trim(), s.ciudad(), usuario);
        em.persist(c);
        em.flush();
        String lista = "B2B".equals(s.tipoCliente()) ? "Lista general B2B" : "Lista web B2C";
        jdbc.update("INSERT INTO crm.condicion_comercial (cliente_id, lista_precio, descuento_pct, linea_credito, dias_credito, vigente_desde) VALUES (:c, :l, 0, 0, 0, :d)",
                Map.of("c", id, "l", lista, "d", LocalDate.now()));
        if (s.contacto() != null && s.contacto().nombre() != null && !s.contacto().nombre().isBlank()) {
            agregarContactoInterno(id, s.contacto(), true, usuario);
        }
        Map<String, Object> det = new LinkedHashMap<>();
        det.put("codigo", codigo);
        det.put("tipoCliente", s.tipoCliente());
        det.put("documento", s.tipoDocumento() + " " + s.numeroDocumento());
        historial(id, "REGISTRO", det, 0, usuario);
        Map<String, Object> evento = new LinkedHashMap<>();
        evento.put("clienteId", id);
        evento.put("codigo", codigo);
        evento.put("tipoCliente", s.tipoCliente());
        evento.put("ciudad", s.ciudad());
        evento.put("razonSocial", c.getRazonSocial());
        evento.put("clienteNombre", c.getRazonSocial());
        evento.put("correo", c.getCorreo());
        evento.put("aceptaPromociones", Boolean.TRUE.equals(s.aceptaPromociones()));
        evento.put("fechaRegistro", c.getCreadoEn());
        evento.put("fechaEvento", c.getCreadoEn());
        evento.put("usuario", usuario);
        outbox.publicar(Outbox.Esquema.crm, "ClienteRegistrado", "CLIENTE", id, evento, usuario);
        return fichaBasica(c);
    }

    // ------------------------------------------------------------------ RF1.2 (ESC-CRM-05)
    @Transactional
    public Map<String, Object> actualizar(long id, ActualizacionCliente a) {
        Cliente c = repo.findById(id).orElseThrow(() -> ErrorNegocio.noEncontrado("CLIENTE_NO_EXISTE", "No existe el cliente " + id));
        if (!c.getVersion().equals(a.version())) {
            throw conflictoVersion(c, a.version());
        }
        Map<String, Object> cambios = new LinkedHashMap<>();
        cambiar(cambios, "razonSocial", c.getRazonSocial(), a.razonSocial().trim(), c::setRazonSocial);
        cambiar(cambios, "nombreComercial", c.getNombreComercial(), vacioANulo(a.nombreComercial()), c::setNombreComercial);
        cambiar(cambios, "telefono", c.getTelefono(), a.telefono().trim(), c::setTelefono);
        cambiar(cambios, "correo", c.getCorreo(), a.correo().trim().toLowerCase(), c::setCorreo);
        cambiar(cambios, "direccion", c.getDireccion(), a.direccion().trim(), c::setDireccion);
        cambiar(cambios, "ciudad", c.getCiudad(), a.ciudad(), c::setCiudad);
        if (cambios.isEmpty()) {
            Map<String, Object> r = fichaBasica(c);
            r.put("resultado", "SIN_CAMBIOS");
            return r;
        }
        String usuario = UsuarioActual.nombre();
        c.tocar(usuario);
        em.flush(); // incrementa version; si otro usuario guardó entre la lectura y este punto → OptimisticLockException (409)
        historial(id, "ACTUALIZACION", cambios, c.getVersion(), usuario);
        Map<String, Object> evento = new LinkedHashMap<>();
        evento.put("clienteId", id);
        evento.put("campos", cambios.keySet());
        evento.put("version", c.getVersion());
        evento.put("fechaEvento", c.getActualizadoEn());
        evento.put("usuario", usuario);
        outbox.publicar(Outbox.Esquema.crm, "ClienteActualizado", "CLIENTE", id, evento, usuario);
        Map<String, Object> r = fichaBasica(c);
        r.put("resultado", "ACTUALIZADO");
        r.put("cambios", cambios);
        return r;
    }

    private ErrorNegocio conflictoVersion(Cliente c, Integer versionLeida) {
        Map<String, Object> det = new LinkedHashMap<>();
        det.put("versionLeida", versionLeida);
        det.put("versionActual", c.getVersion());
        det.put("modificadoPor", c.getActualizadoPor());
        det.put("modificadoEn", c.getActualizadoEn());
        det.put("actual", fichaBasica(c));
        return ErrorNegocio.conflicto("CONFLICTO_VERSION", "Otro usuario (" + c.getActualizadoPor() + ") guardó cambios en este cliente después de que usted lo abrió. "
                + "Sus cambios NO se aplicaron; revise la versión vigente.", det);
    }

    // ------------------------------------------------------------------ RF1.10
    @Transactional
    public Map<String, Object> cambiarEstado(long id, CambioEstado ce) {
        Cliente c = repo.findById(id).orElseThrow(() -> ErrorNegocio.noEncontrado("CLIENTE_NO_EXISTE", "No existe el cliente " + id));
        if (!c.getVersion().equals(ce.version())) throw conflictoVersion(c, ce.version());
        if (c.getEstado().equals(ce.estado())) {
            Map<String, Object> r = fichaBasica(c);
            r.put("resultado", "SIN_CAMBIOS");
            return r;
        }
        String usuario = UsuarioActual.nombre();
        String antes = c.getEstado();
        c.setEstado(ce.estado());
        c.tocar(usuario);
        em.flush();
        Map<String, Object> det = new LinkedHashMap<>();
        det.put("estado", Map.of("antes", antes, "despues", ce.estado()));
        if (ce.motivo() != null) det.put("motivo", ce.motivo());
        historial(id, "CAMBIO_ESTADO", det, c.getVersion(), usuario);
        outbox.publicar(Outbox.Esquema.crm, "ClienteActualizado", "CLIENTE", id,
                Map.of("clienteId", id, "campos", List.of("estado"), "estado", ce.estado(), "fechaEvento", c.getActualizadoEn(), "usuario", usuario), usuario);
        Map<String, Object> r = fichaBasica(c);
        r.put("resultado", "ACTUALIZADO");
        return r;
    }

    // ------------------------------------------------------------------ RF1.7
    public Pagina<Map<String, Object>> buscar(String q, String tipo, String estado, String ciudad, Long segmentoId, Integer pagina, Integer tamano) {
        int size = Pagina.tamanoSeguro(tamano, 20);
        int page = Pagina.paginaSegura(pagina);
        StringBuilder where = new StringBuilder(" WHERE 1=1");
        MapSqlParameterSource p = new MapSqlParameterSource();
        if (q != null && !q.isBlank()) {
            where.append(" AND (c.razon_social ILIKE :q OR c.nombre_comercial ILIKE :q OR c.numero_documento LIKE :qd OR c.codigo ILIKE :q OR c.correo ILIKE :q)");
            p.addValue("q", "%" + q.trim() + "%");
            p.addValue("qd", q.trim() + "%");
        }
        if (tipo != null && !tipo.isBlank()) { where.append(" AND c.tipo_cliente = :tipo"); p.addValue("tipo", tipo); }
        if (estado != null && !estado.isBlank()) { where.append(" AND c.estado = :estado"); p.addValue("estado", estado); }
        if (ciudad != null && !ciudad.isBlank()) { where.append(" AND c.ciudad = :ciudad"); p.addValue("ciudad", ciudad); }
        if (segmentoId != null) {
            where.append(" AND EXISTS (SELECT 1 FROM crm.cliente_segmento s WHERE s.cliente_id = c.id AND s.criterio_id = :seg)");
            p.addValue("seg", segmentoId);
        }
        Long total = jdbc.queryForObject("SELECT count(*) FROM crm.cliente c" + where, p, Long.class);
        p.addValue("lim", size).addValue("off", page * size);
        List<Map<String, Object>> items = jdbc.queryForList(
                "SELECT c.id, c.codigo, c.tipo_cliente, c.tipo_documento, c.numero_documento, c.razon_social, c.nombre_comercial, c.telefono, c.correo, c.ciudad, c.estado, c.version, "
                        + "(SELECT string_agg(cs.nombre, ', ' ORDER BY cs.nombre) FROM crm.cliente_segmento x JOIN crm.segmento cs ON cs.id = x.criterio_id WHERE x.cliente_id = c.id) AS segmentos "
                        + "FROM crm.cliente c" + where + " ORDER BY c.razon_social LIMIT :lim OFFSET :off", p);
        return new Pagina<>(items, page, size, total == null ? 0 : total);
    }

    // ------------------------------------------------------------------ RF1.3, RF1.4, RF1.6, RF1.9 (ficha 360°)
    public Map<String, Object> ficha(long id) {
        Cliente c = repo.findById(id).orElseThrow(() -> ErrorNegocio.noEncontrado("CLIENTE_NO_EXISTE", "No existe el cliente " + id));
        Map<String, Object> f = fichaBasica(c);
        Map<String, Object> p = Map.of("id", id);
        f.put("contactos", jdbc.queryForList("SELECT id, nombre, cargo, telefono, correo, es_principal, creado_en, creado_por FROM crm.contacto_cliente WHERE cliente_id = :id ORDER BY es_principal DESC, id", p));
        // RF1.3/RF1.9: la información comercial depende del perfil (Atención no ve línea de crédito).
        if (UsuarioActual.tieneAlguno("COMERCIAL", "SUPERVISOR_VENTAS", "GERENCIA_COMERCIAL", "GERENCIA_GENERAL", "FINANZAS")) {
            f.put("condiciones", jdbc.queryForList("SELECT lista_precio, descuento_pct, linea_credito, dias_credito, vigente_desde, vigente_hasta FROM crm.condicion_comercial WHERE cliente_id = :id AND vigente ORDER BY id DESC", p));
        } else {
            f.put("condiciones", null);
            f.put("condicionesRestringidas", true);
        }
        f.put("segmentos", jdbc.queryForList("SELECT cs.id, cs.codigo, cs.nombre, x.asignado_en FROM crm.cliente_segmento x JOIN crm.segmento cs ON cs.id = x.criterio_id WHERE x.cliente_id = :id ORDER BY cs.nombre", p));
        f.put("pedidos", jdbc.queryForList("SELECT pedido_id, codigo_pedido, canal, sede, total, estado, fecha_pedido, fecha_evento, asociado_en, actualizado_en FROM crm.pedido_cliente WHERE cliente_id = :id ORDER BY fecha_pedido DESC LIMIT 20", p));
        f.put("casos", jdbc.queryForList("SELECT caso_id, codigo_caso, codigo_libro, tipo_caso, estado, pedido_codigo, motivo, fecha_registro, actualizado_en FROM crm.caso_cliente WHERE cliente_id = :id ORDER BY fecha_registro DESC LIMIT 20", p));
        f.put("interacciones", interacciones(id, 20));
        f.put("resumenCompras", jdbc.queryForMap("SELECT count(*) FILTER (WHERE estado NOT IN ('CANCELADO','PENDIENTE','PENDIENTE_PAGO')) AS pedidos_validos, "
                + "coalesce(sum(total) FILTER (WHERE estado NOT IN ('CANCELADO','PENDIENTE','PENDIENTE_PAGO') AND fecha_pedido >= now() - interval '90 days'),0) AS monto_90d, "
                + "max(fecha_pedido) AS ultima_compra FROM crm.pedido_cliente WHERE cliente_id = :id", p));
        return f;
    }

    public List<Map<String, Object>> interacciones(long clienteId, int limite) {
        return jdbc.queryForList("SELECT id, tipo, descripcion, usuario, canal, fecha_hora FROM crm.interaccion_cliente WHERE cliente_id = :id ORDER BY fecha_hora DESC, id DESC LIMIT :l",
                Map.of("id", clienteId, "l", limite));
    }

    public List<Map<String, Object>> historialCliente(long clienteId) {
        return jdbc.queryForList("SELECT id, accion, detalle::text AS detalle, version_resultante, usuario, canal, instancia, fecha_hora FROM crm.historial_cliente WHERE cliente_id = :id ORDER BY fecha_hora DESC, id DESC LIMIT 100",
                Map.of("id", clienteId));
    }

    // ------------------------------------------------------------------ RF1.5
    @Transactional
    public Map<String, Object> registrarInteraccion(long clienteId, NuevaInteraccion n) {
        existeOError(clienteId);
        String usuario = UsuarioActual.nombre();
        MapSqlParameterSource p = new MapSqlParameterSource().addValue("c", clienteId).addValue("t", n.tipo())
                .addValue("d", n.descripcion().trim()).addValue("u", usuario);
        Map<String, Object> r = jdbc.queryForMap("INSERT INTO crm.interaccion_cliente (cliente_id, tipo, descripcion, usuario, canal) VALUES (:c, :t, :d, :u, 'BACKOFFICE') "
                + "RETURNING id, tipo, descripcion, usuario, canal, fecha_hora", p);
        return r;
    }

    @Transactional
    public Map<String, Object> agregarContacto(long clienteId, ContactoInicial c) {
        existeOError(clienteId);
        return agregarContactoInterno(clienteId, c, false, UsuarioActual.nombre());
    }

    private Map<String, Object> agregarContactoInterno(long clienteId, ContactoInicial c, boolean principal, String usuario) {
        MapSqlParameterSource p = new MapSqlParameterSource().addValue("c", clienteId).addValue("n", c.nombre().trim())
                .addValue("cargo", c.cargo()).addValue("t", vacioANulo(c.telefono())).addValue("e", vacioANulo(c.correo()))
                .addValue("pr", principal).addValue("u", usuario);
        Map<String, Object> r = jdbc.queryForMap("INSERT INTO crm.contacto_cliente (cliente_id, nombre, cargo, telefono, correo, es_principal, creado_por) "
                + "VALUES (:c, :n, :cargo, :t, :e, :pr, :u) RETURNING id, nombre, cargo, telefono, correo, es_principal, creado_en, creado_por", p);
        historial(clienteId, "CONTACTO_AGREGADO", Map.of("contacto", c.nombre().trim()), versionActual(clienteId), usuario);
        return r;
    }

    // ------------------------------------------------------------------ ConsultaClientes (api)
    @Override
    public Optional<ClienteResumen> obtener(long clienteId) {
        return repo.findById(clienteId).map(c -> new ClienteResumen(c.getId(), c.getCodigo(), c.getTipoCliente(), c.getTipoDocumento(),
                c.getNumeroDocumento(), c.getRazonSocial(), c.getCorreo(), c.getTelefono(), c.getCiudad(), c.getEstado()));
    }

    @Override
    public Optional<CondicionesComerciales> condiciones(long clienteId) {
        return jdbc.query("SELECT lista_precio, descuento_pct, linea_credito, dias_credito FROM crm.condicion_comercial WHERE cliente_id = :id AND vigente ORDER BY id DESC LIMIT 1",
                Map.of("id", clienteId), (rs, i) -> new CondicionesComerciales(rs.getString(1), rs.getBigDecimal(2), rs.getBigDecimal(3), rs.getInt(4))).stream().findFirst();
    }

    @Override
    public List<ClienteResumen> clientesDeSegmento(long criterioId) {
        return jdbc.query("SELECT c.id, c.codigo, c.tipo_cliente, c.tipo_documento, c.numero_documento, c.razon_social, c.correo, c.telefono, c.ciudad, c.estado "
                        + "FROM crm.cliente_segmento s JOIN crm.cliente c ON c.id = s.cliente_id WHERE s.criterio_id = :id ORDER BY c.razon_social",
                Map.of("id", criterioId), (rs, i) -> new ClienteResumen(rs.getLong(1), rs.getString(2), rs.getString(3), rs.getString(4), rs.getString(5),
                        rs.getString(6), rs.getString(7), rs.getString(8), rs.getString(9), rs.getString(10)));
    }

    @Override
    public Optional<String> nombreSegmento(long criterioId) {
        return jdbc.queryForList("SELECT nombre FROM crm.segmento WHERE id = :id", Map.of("id", criterioId), String.class).stream().findFirst();
    }

    // ------------------------------------------------------------------ utilidades
    Map<String, Object> fichaBasica(Cliente c) {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("id", c.getId());
        m.put("codigo", c.getCodigo());
        m.put("tipoCliente", c.getTipoCliente());
        m.put("tipoDocumento", c.getTipoDocumento());
        m.put("numeroDocumento", c.getNumeroDocumento());
        m.put("razonSocial", c.getRazonSocial());
        m.put("nombreComercial", c.getNombreComercial());
        m.put("telefono", c.getTelefono());
        m.put("correo", c.getCorreo());
        m.put("direccion", c.getDireccion());
        m.put("ciudad", c.getCiudad());
        m.put("estado", c.getEstado());
        m.put("creadoEn", c.getCreadoEn());
        m.put("creadoPor", c.getCreadoPor());
        m.put("actualizadoEn", c.getActualizadoEn());
        m.put("actualizadoPor", c.getActualizadoPor());
        m.put("version", c.getVersion());
        m.put("instancia", instancia.nombre());
        return m;
    }

    private void historial(long clienteId, String accion, Map<String, Object> detalle, Integer version, String usuario) {
        String json;
        try {
            json = om.writeValueAsString(detalle);
        } catch (JsonProcessingException e) {
            json = "{}";
        }
        jdbc.update("INSERT INTO crm.historial_cliente (cliente_id, accion, detalle, version_resultante, usuario, canal, instancia) VALUES (:c, :a, CAST(:d AS jsonb), :v, :u, 'BACKOFFICE', :i)",
                new MapSqlParameterSource().addValue("c", clienteId).addValue("a", accion).addValue("d", json)
                        .addValue("v", version == null ? 0 : version).addValue("u", usuario).addValue("i", instancia.nombre()));
    }

    private int versionActual(long clienteId) {
        Integer v = jdbc.queryForObject("SELECT version FROM crm.cliente WHERE id = :id", Map.of("id", clienteId), Integer.class);
        return v == null ? 0 : v;
    }

    private void existeOError(long clienteId) {
        if (!repo.existsById(clienteId)) throw ErrorNegocio.noEncontrado("CLIENTE_NO_EXISTE", "No existe el cliente " + clienteId);
    }

    private static void cambiar(Map<String, Object> cambios, String campo, String antes, String despues, java.util.function.Consumer<String> setter) {
        if (!Objects.equals(antes, despues)) {
            Map<String, Object> d = new LinkedHashMap<>();
            d.put("antes", antes);
            d.put("despues", despues);
            cambios.put(campo, d);
            setter.accept(despues);
        }
    }

    private static String vacioANulo(String s) {
        return s == null || s.isBlank() ? null : s.trim();
    }

    static void validarDocumento(String tipoCliente, String tipoDoc, String numero) {
        if ("B2B".equals(tipoCliente) && !"RUC".equals(tipoDoc)) {
            throw ErrorNegocio.invalido("DOCUMENTO_INVALIDO", "Un cliente B2B se registra con RUC", Map.of("campos", Map.of("tipoDocumento", "Un cliente B2B se registra con RUC")));
        }
        if ("RUC".equals(tipoDoc) && !numero.matches("^(10|15|17|20)[0-9]{9}$")) {
            throw ErrorNegocio.invalido("DOCUMENTO_INVALIDO", "El RUC debe tener 11 dígitos y empezar con 10, 15, 17 o 20", Map.of("campos", Map.of("numeroDocumento", "RUC inválido (11 dígitos)")));
        }
        if ("DNI".equals(tipoDoc) && !numero.matches("^[0-9]{8}$")) {
            throw ErrorNegocio.invalido("DOCUMENTO_INVALIDO", "El DNI debe tener 8 dígitos", Map.of("campos", Map.of("numeroDocumento", "DNI inválido (8 dígitos)")));
        }
    }

    static BigDecimal cero(BigDecimal b) {
        return b == null ? BigDecimal.ZERO : b;
    }
}
