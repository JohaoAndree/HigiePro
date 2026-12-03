package com.higiepro.clientes.service;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.higiepro.comun.ErrorNegocio;
import com.higiepro.seguridad.UsuarioActual;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.jdbc.core.namedparam.MapSqlParameterSource;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * Segmentación dinámica (RF1.8, ESC-CRM-09, 4.1 D6): los criterios son datos (reglas JSON) evaluados en
 * ejecución sobre la información comercial del propio CRM. Crear o cambiar un criterio no requiere desplegar.
 */
@Service
public class SegmentacionService {
    private static final Logger log = LoggerFactory.getLogger(SegmentacionService.class);
    /** Campos permitidos (lista blanca) → expresión SQL sobre la vista base. */
    private static final Map<String, String> CAMPOS = Map.of(
            "tipo_cliente", "tipo_cliente",
            "ciudad", "ciudad",
            "estado", "estado",
            "monto_90d", "monto_90d",
            "pedidos_90d", "pedidos_90d",
            "pedidos_web_90d", "pedidos_web_90d",
            "dias_sin_compra", "dias_sin_compra");
    private static final Set<String> NUMERICOS = Set.of("monto_90d", "pedidos_90d", "pedidos_web_90d", "dias_sin_compra");
    private static final Set<String> OPERADORES = Set.of("=", "<>", ">=", "<=", ">", "<");

    private static final String BASE = """
            WITH base AS (
              SELECT c.id, c.tipo_cliente, c.ciudad, c.estado,
                coalesce(sum(p.total) FILTER (WHERE p.fecha_pedido >= now() - interval '90 days' AND p.estado NOT IN ('CANCELADO','PENDIENTE','PENDIENTE_PAGO')), 0) AS monto_90d,
                count(p.pedido_id) FILTER (WHERE p.fecha_pedido >= now() - interval '90 days' AND p.estado NOT IN ('CANCELADO','PENDIENTE','PENDIENTE_PAGO')) AS pedidos_90d,
                count(p.pedido_id) FILTER (WHERE p.canal = 'ECOMMERCE' AND p.fecha_pedido >= now() - interval '90 days' AND p.estado NOT IN ('CANCELADO','PENDIENTE','PENDIENTE_PAGO')) AS pedidos_web_90d,
                coalesce(extract(day FROM now() - max(p.fecha_pedido) FILTER (WHERE p.estado NOT IN ('CANCELADO','PENDIENTE','PENDIENTE_PAGO'))), 9999) AS dias_sin_compra
              FROM crm.cliente c LEFT JOIN crm.pedido_cliente p ON p.cliente_id = c.id
              GROUP BY c.id, c.tipo_cliente, c.ciudad, c.estado)
            """;

    public record Condicion(@NotBlank String campo, @NotBlank String op, @NotNull Object valor) {}

    public record SolicitudCriterio(@NotBlank @Pattern(regexp = "^[A-Z0-9_]{3,40}$", message = "Use MAYÚSCULAS, dígitos y _") String codigo,
                                    @NotBlank @Size(max = 120) String nombre, @Size(max = 300) String descripcion,
                                    @NotNull List<Condicion> condiciones, Boolean activo) {}

    private final NamedParameterJdbcTemplate jdbc;
    private final ObjectMapper om;

    public SegmentacionService(NamedParameterJdbcTemplate jdbc, ObjectMapper om) {
        this.jdbc = jdbc;
        this.om = om;
    }

    public List<Map<String, Object>> listar() {
        return jdbc.queryForList("SELECT s.id, s.codigo, s.nombre, s.descripcion, s.regla::text AS regla, s.activo, s.creado_por, s.creado_en, s.actualizado_por, s.actualizado_en, s.ultimo_calculo_en, "
                + "(SELECT count(*) FROM crm.cliente_segmento x WHERE x.criterio_id = s.id) AS clientes FROM crm.criterio_segmentacion s ORDER BY s.id", Map.of());
    }

    public List<Map<String, Object>> clientes(long criterioId) {
        return jdbc.queryForList("SELECT c.id, c.codigo, c.razon_social, c.tipo_cliente, c.ciudad, c.estado, x.asignado_en FROM crm.cliente_segmento x JOIN crm.cliente c ON c.id = x.cliente_id "
                + "WHERE x.criterio_id = :id ORDER BY c.razon_social", Map.of("id", criterioId));
    }

    /** Crea o reemplaza un criterio y lo aplica de inmediato (sin redesplegar). */
    @Transactional
    public Map<String, Object> guardar(SolicitudCriterio s) {
        String regla = validarYSerializar(s.condiciones());
        String usuario = UsuarioActual.nombre();
        MapSqlParameterSource p = new MapSqlParameterSource().addValue("c", s.codigo()).addValue("n", s.nombre())
                .addValue("d", s.descripcion()).addValue("r", regla).addValue("a", s.activo() == null || s.activo()).addValue("u", usuario);
        Long id = jdbc.queryForObject("""
                INSERT INTO crm.criterio_segmentacion (codigo, nombre, descripcion, regla, activo, creado_por, actualizado_por)
                VALUES (:c, :n, :d, CAST(:r AS jsonb), :a, :u, :u)
                ON CONFLICT (codigo) DO UPDATE SET nombre = EXCLUDED.nombre, descripcion = EXCLUDED.descripcion, regla = EXCLUDED.regla,
                  activo = EXCLUDED.activo, actualizado_por = EXCLUDED.actualizado_por, actualizado_en = clock_timestamp()
                RETURNING id""", p, Long.class);
        int asignados = recalcular(id, usuario);
        Map<String, Object> r = new LinkedHashMap<>();
        r.put("id", id);
        r.put("codigo", s.codigo());
        r.put("clientesAsignados", asignados);
        r.put("regla", regla);
        r.put("aplicadoPor", usuario);
        return r;
    }

    @Transactional
    public Map<String, Object> recalcularTodos(String usuario) {
        Map<String, Object> r = new LinkedHashMap<>();
        for (Long id : jdbc.queryForList("SELECT id FROM crm.criterio_segmentacion ORDER BY id", Map.of(), Long.class)) {
            r.put(String.valueOf(id), recalcular(id, usuario));
        }
        return r;
    }

    int recalcular(long criterioId, String usuario) {
        Map<String, Object> fila = jdbc.queryForMap("SELECT regla::text AS regla, activo FROM crm.criterio_segmentacion WHERE id = :id", Map.of("id", criterioId));
        jdbc.update("DELETE FROM crm.cliente_segmento WHERE criterio_id = :id", Map.of("id", criterioId));
        int n = 0;
        if (Boolean.TRUE.equals(fila.get("activo"))) {
            MapSqlParameterSource p = new MapSqlParameterSource("crit", criterioId).addValue("u", usuario);
            String where = construirWhere(leer(String.valueOf(fila.get("regla"))), p);
            n = jdbc.update(BASE + "INSERT INTO crm.cliente_segmento (cliente_id, criterio_id, asignado_por) SELECT id, :crit, :u FROM base WHERE " + where, p);
        }
        jdbc.update("UPDATE crm.criterio_segmentacion SET ultimo_calculo_en = clock_timestamp() WHERE id = :id", Map.of("id", criterioId));
        return n;
    }

    /** Recalcula periódicamente (los pedidos llegan por eventos). Bloqueo consultivo: una sola réplica a la vez. */
    @Scheduled(initialDelay = 90_000, fixedDelay = 600_000)
    @Transactional
    public void recalculoProgramado() {
        Boolean ok = jdbc.queryForObject("SELECT pg_try_advisory_xact_lock(4101)", Map.of(), Boolean.class);
        if (!Boolean.TRUE.equals(ok)) return;
        try {
            recalcularTodos("sistema");
        } catch (RuntimeException e) {
            log.warn("Recalculo de segmentos falló: {}", e.getMessage());
        }
    }

    private List<Condicion> leer(String json) {
        try {
            JsonNode n = om.readTree(json).path("condiciones");
            List<Condicion> r = new ArrayList<>();
            for (JsonNode c : n) {
                Object valor = c.path("valor").isNumber() ? c.path("valor").decimalValue() : c.path("valor").asText();
                r.add(new Condicion(c.path("campo").asText(), c.path("op").asText(), valor));
            }
            return r;
        } catch (Exception e) {
            throw ErrorNegocio.invalido("REGLA_INVALIDA", "La regla almacenada no es válida");
        }
    }

    private String validarYSerializar(List<Condicion> condiciones) {
        if (condiciones.isEmpty()) throw ErrorNegocio.invalido("REGLA_INVALIDA", "Agregue al menos una condición");
        construirWhere(condiciones, new MapSqlParameterSource());
        try {
            return om.writeValueAsString(Map.of("condiciones", condiciones));
        } catch (Exception e) {
            throw ErrorNegocio.invalido("REGLA_INVALIDA", e.getMessage());
        }
    }

    private String construirWhere(List<Condicion> condiciones, MapSqlParameterSource p) {
        List<String> partes = new ArrayList<>();
        int i = 0;
        for (Condicion c : condiciones) {
            String col = CAMPOS.get(c.campo());
            if (col == null) throw ErrorNegocio.invalido("CAMPO_NO_PERMITIDO", "Campo no permitido: " + c.campo() + ". Use: " + CAMPOS.keySet());
            if (!OPERADORES.contains(c.op())) throw ErrorNegocio.invalido("OPERADOR_NO_PERMITIDO", "Operador no permitido: " + c.op());
            String param = "v" + (i++);
            if (NUMERICOS.contains(c.campo())) {
                try {
                    p.addValue(param, new BigDecimal(String.valueOf(c.valor())));
                } catch (NumberFormatException e) {
                    throw ErrorNegocio.invalido("VALOR_INVALIDO", "El campo " + c.campo() + " requiere un número");
                }
            } else {
                if (!Set.of("=", "<>").contains(c.op())) throw ErrorNegocio.invalido("OPERADOR_NO_PERMITIDO", "Para " + c.campo() + " use = o <>");
                p.addValue(param, String.valueOf(c.valor()));
            }
            partes.add(col + " " + c.op() + " :" + param);
        }
        return String.join(" AND ", partes);
    }
}
