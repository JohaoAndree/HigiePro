package com.higiepro.notificaciones.service;

import com.higiepro.clientes.api.ConsultaClientes;
import com.higiepro.clientes.api.ConsultaClientes.ClienteResumen;
import com.higiepro.comun.ErrorNegocio;
import com.higiepro.comun.Pagina;
import com.higiepro.comun.Parametros;
import com.higiepro.seguridad.UsuarioActual;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import org.springframework.jdbc.core.namedparam.MapSqlParameterSource;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.nio.charset.StandardCharsets;
import java.time.LocalDate;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/** Historial de notificaciones (RF5.5, ESC-ND-08) y campañas promocionales con consentimiento (RF5.4, RES-01). */
@Service
public class ServicioNotificaciones {

    public record SolicitudCampana(@NotBlank @Size(max = 120) String nombre, @NotNull Long segmentoId,
                                   @NotBlank @Size(max = 200) String asunto, @NotBlank @Size(max = 1000) String mensaje,
                                   @NotNull LocalDate vigenteHasta) {}

    private static final String COLUMNAS = "n.id, n.evento_id, n.canal, n.tipo, n.categoria, n.cliente_id, n.destinatario, n.asunto, n.cuerpo, n.referencia, n.estado, "
            + "n.intentos, n.proximo_intento_en, n.ultimo_error, n.proveedor, n.id_mensaje_proveedor, n.reloj_factor, n.evento_creado_en, n.encolada_en, n.entregada_en, "
            + "round(extract(epoch FROM (n.encolada_en - n.evento_creado_en)) * 1000) AS ms_evento_a_cola";

    private final NamedParameterJdbcTemplate jdbc;
    private final ConsultaClientes clientes;
    private final Parametros parametros;

    public ServicioNotificaciones(NamedParameterJdbcTemplate jdbc, ConsultaClientes clientes, Parametros parametros) {
        this.jdbc = jdbc;
        this.clientes = clientes;
        this.parametros = parametros;
    }

    public Pagina<Map<String, Object>> listar(Long clienteId, String estado, String tipo, String referencia, Integer pagina, Integer tamano) {
        int size = Pagina.tamanoSeguro(tamano, 20);
        int page = Pagina.paginaSegura(pagina);
        StringBuilder w = new StringBuilder(" WHERE 1=1");
        MapSqlParameterSource p = new MapSqlParameterSource();
        if (clienteId != null) { w.append(" AND n.cliente_id = :c"); p.addValue("c", clienteId); }
        if (estado != null && !estado.isBlank()) { w.append(" AND n.estado = :e"); p.addValue("e", estado); }
        if (tipo != null && !tipo.isBlank()) { w.append(" AND n.tipo = :t"); p.addValue("t", tipo); }
        if (referencia != null && !referencia.isBlank()) { w.append(" AND n.referencia = :r"); p.addValue("r", referencia); }
        Long total = jdbc.queryForObject("SELECT count(*) FROM notificaciones.notificacion n" + w, p, Long.class);
        p.addValue("lim", size).addValue("off", page * size);
        List<Map<String, Object>> items = jdbc.queryForList("SELECT " + COLUMNAS + " FROM notificaciones.notificacion n" + w
                + " ORDER BY n.encolada_en DESC, n.id DESC LIMIT :lim OFFSET :off", p);
        return new Pagina<>(items, page, size, total == null ? 0 : total);
    }

    public Map<String, Object> detalle(long id) {
        Map<String, Object> n = jdbc.queryForList("SELECT " + COLUMNAS + " FROM notificaciones.notificacion n WHERE n.id = :id", Map.of("id", id)).stream().findFirst()
                .orElseThrow(() -> ErrorNegocio.noEncontrado("NOTIFICACION_NO_EXISTE", "No existe la notificación " + id));
        Map<String, Object> r = new LinkedHashMap<>(n);
        r.put("bitacora", jdbc.queryForList("SELECT intento, proveedor, resultado, detalle, duracion_ms, destinatario, fecha_hora FROM notificaciones.bitacora_envio WHERE notificacion_id = :id ORDER BY fecha_hora, id",
                Map.of("id", id)));
        return r;
    }

    public Map<String, Object> resumen() {
        Map<String, Object> r = new LinkedHashMap<>();
        r.put("porEstado", jdbc.queryForList("SELECT estado, count(*) AS cantidad FROM notificaciones.notificacion GROUP BY estado ORDER BY estado", Map.of()));
        r.put("latenciaEventoACola", jdbc.queryForMap("""
                SELECT count(*) AS muestras,
                       round(percentile_cont(0.5) WITHIN GROUP (ORDER BY extract(epoch FROM (encolada_en - evento_creado_en)) * 1000)::numeric, 0) AS p50_ms,
                       round(percentile_cont(0.95) WITHIN GROUP (ORDER BY extract(epoch FROM (encolada_en - evento_creado_en)) * 1000)::numeric, 0) AS p95_ms,
                       round(max(extract(epoch FROM (encolada_en - evento_creado_en)) * 1000)::numeric, 0) AS max_ms
                FROM notificaciones.notificacion WHERE categoria = 'TRANSACCIONAL' AND evento_creado_en IS NOT NULL
                  AND encolada_en > now() - interval '7 days'""", Map.of()));
        r.put("relojFactor", parametros.relojFactor());
        return r;
    }

    public Pagina<Map<String, Object>> deCliente(long clienteId) {
        return listar(clienteId, null, null, null, 0, 50);
    }

    @Transactional
    public Map<String, Object> crearCampana(SolicitudCampana s) {
        if (s.vigenteHasta().isBefore(LocalDate.now())) throw ErrorNegocio.invalido("CAMPANA_VENCIDA", "Solo se envían promociones vigentes");
        String segmento = clientes.nombreSegmento(s.segmentoId()).orElseThrow(() -> ErrorNegocio.invalido("SEGMENTO_NO_EXISTE", "Segmento desconocido"));
        List<ClienteResumen> destinatarios = clientes.clientesDeSegmento(s.segmentoId());
        String usuario = UsuarioActual.nombre();
        Long campana = jdbc.queryForObject("INSERT INTO notificaciones.campana (nombre, segmento_id, segmento_nombre, asunto, mensaje, vigente_hasta, creada_por) "
                        + "VALUES (:n, :s, :sn, :a, :m, :v, :u) RETURNING id",
                new MapSqlParameterSource("n", s.nombre()).addValue("s", s.segmentoId()).addValue("sn", segmento).addValue("a", s.asunto())
                        .addValue("m", s.mensaje()).addValue("v", s.vigenteHasta()).addValue("u", usuario), Long.class);
        int encoladas = 0, omitidas = 0;
        for (ClienteResumen c : destinatarios) {
            Boolean consiente = jdbc.queryForList("SELECT acepta_promociones FROM notificaciones.preferencia_cliente WHERE cliente_id = :c",
                    Map.of("c", c.id()), Boolean.class).stream().findFirst().orElse(false);
            if (!c.activo() || !Boolean.TRUE.equals(consiente)) {
                omitidas++;
                continue;
            }
            UUID evento = UUID.nameUUIDFromBytes(("campana-" + campana + "-cliente-" + c.id()).getBytes(StandardCharsets.UTF_8));
            encoladas += jdbc.update("INSERT INTO notificaciones.notificacion (evento_id, canal, tipo, categoria, prioridad, cliente_id, destinatario, asunto, cuerpo, referencia, estado, reloj_factor, evento_creado_en) "
                            + "VALUES (:e, 'EMAIL', 'PROMOCION', 'PROMOCIONAL', 5, :c, :d, :a, :m, :r, 'ENCOLADA', :f, clock_timestamp()) ON CONFLICT (evento_id, canal) DO NOTHING",
                    new MapSqlParameterSource("e", evento).addValue("c", c.id()).addValue("d", c.correo()).addValue("a", s.asunto())
                            .addValue("m", "Hola " + c.razonSocial() + ": " + s.mensaje()).addValue("r", "CAMPANA-" + campana).addValue("f", parametros.relojFactor()));
        }
        jdbc.update("UPDATE notificaciones.campana SET destinatarios = :d, omitidos_sin_consentimiento = :o WHERE id = :id",
                Map.of("d", encoladas, "o", omitidas, "id", campana));
        Map<String, Object> r = new LinkedHashMap<>();
        r.put("campanaId", campana);
        r.put("segmento", segmento);
        r.put("encoladas", encoladas);
        r.put("omitidasSinConsentimientoOInactivas", omitidas);
        return r;
    }

    public List<Map<String, Object>> campanas() {
        return jdbc.queryForList("SELECT id, nombre, segmento_nombre, asunto, vigente_hasta, destinatarios, omitidos_sin_consentimiento, creada_por, creada_en FROM notificaciones.campana ORDER BY id DESC LIMIT 50", Map.of());
    }
}
