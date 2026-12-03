package com.higiepro.dashboard.service;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.higiepro.atencion.api.ConsultaCasos;
import com.higiepro.comun.ErrorNegocio;
import com.higiepro.comun.Instancia;
import com.higiepro.comun.Parametros;
import com.higiepro.pedidos.api.GestionPedidos;
import com.higiepro.seguridad.UsuarioActual;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;
import org.springframework.jdbc.core.namedparam.MapSqlParameterSource;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.stream.Collectors;

/**
 * Dashboard (P-08, RF5.6–RF5.10). Los indicadores son DEFINICIONES configurables (ESC-ND-09) evaluadas sobre tablas de
 * hechos propias alimentadas por eventos (ESCC-01). Cada número permite ver sus registros de origen y conciliarse con
 * el módulo dueño de los datos (requisito de trazabilidad del encargo).
 */
@Service
public class ServicioDashboard {
    private static final ZoneId LIMA = ZoneId.of("America/Lima");
    private static final Map<String, String> FECHA = Map.of("hechos_ventas", "confirmado_en", "hechos_pedidos", "creado_en",
            "hechos_casos", "registrado_en", "hecho_cliente", "registrado_en");
    private static final Map<String, Set<String>> CAMPOS = Map.of(
            "hechos_ventas", Set.of("canal", "sede", "tipo_cliente", "codigo_pedido", "cliente_id"),
            "hechos_pedidos", Set.of("canal", "sede", "estado", "codigo_pedido", "cliente_id"),
            "hechos_casos", Set.of("tipo", "estado", "motivo", "codigo_caso", "cliente_id"),
            "hecho_cliente", Set.of("tipo_cliente", "ciudad"));
    private static final Map<String, Set<String>> MEDIDAS = Map.of(
            "hechos_ventas", Set.of("CONTAR", "SUMAR_MONTO", "SUMAR_UNIDADES", "PROMEDIO_MONTO", "CONTAR_CLIENTES"),
            "hechos_pedidos", Set.of("CONTAR", "SUMAR_MONTO", "PROMEDIO_MONTO", "CONTAR_CLIENTES"),
            "hechos_casos", Set.of("CONTAR", "CONTAR_CLIENTES"),
            "hecho_cliente", Set.of("CONTAR"));

    public record Filtro(String campo, String op, Object valor) {}

    public record SolicitudIndicador(@NotBlank @Pattern(regexp = "^[A-Z0-9_]{3,40}$", message = "Use MAYÚSCULAS, dígitos y _") String codigo,
                                     @NotBlank @Size(max = 120) String nombre, @Size(max = 300) String descripcion,
                                     @NotBlank String fuente, @NotBlank String medida, List<Filtro> filtros, String agruparPor,
                                     @Pattern(regexp = "numero|moneda") String formato, @Pattern(regexp = "kpi|barras|linea|torta") String visual) {}

    private final NamedParameterJdbcTemplate jdbc;
    private final ObjectMapper om;
    private final GestionPedidos pedidos;
    private final ConsultaCasos casos;
    private final Parametros parametros;
    private final Instancia instancia;

    public ServicioDashboard(NamedParameterJdbcTemplate jdbc, ObjectMapper om, GestionPedidos pedidos, ConsultaCasos casos,
                             Parametros parametros, Instancia instancia) {
        this.jdbc = jdbc;
        this.om = om;
        this.pedidos = pedidos;
        this.casos = casos;
        this.parametros = parametros;
        this.instancia = instancia;
    }

    public record Periodo(OffsetDateTime desde, OffsetDateTime hasta, LocalDate dDesde, LocalDate dHasta) {}

    public static Periodo periodo(LocalDate desde, LocalDate hasta) {
        LocalDate h = hasta == null ? LocalDate.now(LIMA) : hasta;
        LocalDate d = desde == null ? h.minusDays(29) : desde;
        if (d.isAfter(h)) throw ErrorNegocio.invalido("PERIODO_INVALIDO", "La fecha inicial es posterior a la final");
        return new Periodo(d.atStartOfDay(LIMA).toOffsetDateTime(), h.plusDays(1).atStartOfDay(LIMA).toOffsetDateTime(), d, h);
    }

    // ------------------------------------------------------------------ RF5.6
    public Map<String, Object> metricas(LocalDate desde, LocalDate hasta) {
        long t0 = System.nanoTime();
        Periodo per = periodo(desde, hasta);
        Set<String> roles = UsuarioActual.roles();
        List<Map<String, Object>> defs = jdbc.queryForList("SELECT codigo, nombre, descripcion, fuente, medida, filtros::text AS filtros, agrupar_por, formato, visual, roles, orden, es_base, creado_por, creado_en "
                + "FROM dashboard.definicion_indicador WHERE activo ORDER BY orden, codigo", Map.of());
        List<Map<String, Object>> indicadores = new ArrayList<>();
        for (Map<String, Object> d : defs) {
            Set<String> permitidos = Set.of(String.valueOf(d.get("roles")).split(","));
            if (permitidos.stream().noneMatch(roles::contains)) continue;
            Map<String, Object> ind = new LinkedHashMap<>(d);
            ind.remove("roles");
            try {
                if (d.get("agrupar_por") == null) {
                    ind.put("valor", valor(d, per));
                } else {
                    ind.put("serie", serie(d, per));
                }
            } catch (RuntimeException e) {
                ind.put("error", "No disponible: " + e.getMessage());
            }
            indicadores.add(ind);
        }
        Map<String, Object> r = new LinkedHashMap<>();
        r.put("periodo", Map.of("desde", per.dDesde().toString(), "hasta", per.dHasta().toString()));
        r.put("indicadores", indicadores);
        r.put("fuentes", fuentes());
        r.put("relojFactor", parametros.relojFactor());
        r.put("generadoEn", OffsetDateTime.now());
        r.put("duracionMs", (System.nanoTime() - t0) / 1_000_000);
        r.put("instancia", instancia.nombre());
        return r;
    }

    /** ESC-ND-10: estado de las fuentes con detección de latido del procesador de eventos. */
    public List<Map<String, Object>> fuentes() {
        List<Map<String, Object>> filas = jdbc.queryForList("SELECT fuente, descripcion, estado, detalle, ultimo_ok_en, ultimo_fallo_en, detectado_en, actualizado_en, "
                + "extract(epoch FROM (clock_timestamp() - actualizado_en)) AS segundos_sin_actualizar FROM dashboard.estado_fuente ORDER BY fuente", Map.of());
        for (Map<String, Object> f : filas) {
            double sinActualizar = ((Number) f.get("segundos_sin_actualizar")).doubleValue();
            if ("PROCESADOR_EVENTOS".equals(f.get("fuente")) && sinActualizar > 15) {
                f.put("estado", "NO_DISPONIBLE");
                f.put("detalle", "Sin latido del worker hace " + Math.round(sinActualizar) + " s: los indicadores por eventos pueden estar desactualizados");
            } else if (!"PROCESADOR_EVENTOS".equals(f.get("fuente")) && sinActualizar > 60) {
                f.put("estado", "DESCONOCIDO");
                f.put("detalle", "Sin verificación reciente (worker detenido)");
            }
        }
        return filas;
    }

    Object valor(Map<String, Object> d, Periodo per) {
        Consulta c = consulta(d, per);
        return jdbc.queryForObject("SELECT " + c.medida() + " AS valor FROM dashboard." + d.get("fuente") + c.where(), c.params(), Object.class);
    }

    List<Map<String, Object>> serie(Map<String, Object> d, Periodo per) {
        Consulta c = consulta(d, per);
        String grupo = expresionGrupo(String.valueOf(d.get("fuente")), String.valueOf(d.get("agrupar_por")));
        return jdbc.queryForList("SELECT " + grupo + " AS grupo, " + c.medida() + " AS valor FROM dashboard." + d.get("fuente") + c.where()
                + " GROUP BY 1 ORDER BY 1", c.params());
    }

    record Consulta(String medida, String where, MapSqlParameterSource params) {}

    Consulta consulta(Map<String, Object> d, Periodo per) {
        String fuente = String.valueOf(d.get("fuente"));
        String medida = String.valueOf(d.get("medida"));
        validarFuenteMedida(fuente, medida);
        MapSqlParameterSource p = new MapSqlParameterSource("desde", per.desde()).addValue("hasta", per.hasta());
        StringBuilder w = new StringBuilder(" WHERE " + FECHA.get(fuente) + " >= :desde AND " + FECHA.get(fuente) + " < :hasta");
        if ("hechos_ventas".equals(fuente)) w.append(" AND anulado_en IS NULL");
        List<Filtro> filtros = leerFiltros(d.get("filtros") == null ? "[]" : String.valueOf(d.get("filtros")));
        int i = 0;
        for (Filtro f : filtros) {
            if (!CAMPOS.get(fuente).contains(f.campo())) throw ErrorNegocio.invalido("CAMPO_NO_PERMITIDO", "Campo no permitido en " + fuente + ": " + f.campo());
            String nombre = "f" + (i++);
            switch (f.op()) {
                case "=" -> { w.append(" AND ").append(f.campo()).append(" = :").append(nombre); p.addValue(nombre, String.valueOf(f.valor())); }
                case "<>" -> { w.append(" AND ").append(f.campo()).append(" <> :").append(nombre); p.addValue(nombre, String.valueOf(f.valor())); }
                case "in" -> {
                    List<String> valores = f.valor() instanceof List<?> l ? l.stream().map(String::valueOf).toList() : List.of(String.valueOf(f.valor()));
                    w.append(" AND ").append(f.campo()).append(" IN (:").append(nombre).append(")");
                    p.addValue(nombre, valores);
                }
                default -> throw ErrorNegocio.invalido("OPERADOR_NO_PERMITIDO", "Operador no permitido: " + f.op());
            }
        }
        String sqlMedida = switch (medida) {
            case "CONTAR" -> "count(*)";
            case "SUMAR_MONTO" -> "coalesce(sum(monto), 0)";
            case "SUMAR_UNIDADES" -> "coalesce(sum(unidades), 0)";
            case "PROMEDIO_MONTO" -> "coalesce(round(avg(monto), 2), 0)";
            case "CONTAR_CLIENTES" -> "count(DISTINCT cliente_id)";
            default -> throw ErrorNegocio.invalido("MEDIDA_NO_PERMITIDA", medida);
        };
        return new Consulta(sqlMedida, w.toString(), p);
    }

    private String expresionGrupo(String fuente, String agrupar) {
        if ("dia".equals(agrupar)) return "to_char(" + FECHA.get(fuente) + " AT TIME ZONE 'America/Lima', 'YYYY-MM-DD')";
        if (!CAMPOS.get(fuente).contains(agrupar)) throw ErrorNegocio.invalido("AGRUPACION_NO_PERMITIDA", "No se puede agrupar " + fuente + " por " + agrupar);
        return agrupar;
    }

    private void validarFuenteMedida(String fuente, String medida) {
        if (!MEDIDAS.containsKey(fuente)) throw ErrorNegocio.invalido("FUENTE_NO_PERMITIDA", "Fuentes: " + MEDIDAS.keySet());
        if (!MEDIDAS.get(fuente).contains(medida)) throw ErrorNegocio.invalido("MEDIDA_NO_PERMITIDA", "Medidas para " + fuente + ": " + MEDIDAS.get(fuente));
    }

    private List<Filtro> leerFiltros(String json) {
        try {
            List<Filtro> r = new ArrayList<>();
            for (JsonNode n : om.readTree(json)) {
                JsonNode v = n.path("valor");
                Object valor = v.isArray() ? om.convertValue(v, List.class) : v.asText();
                r.add(new Filtro(n.path("campo").asText(), n.path("op").asText(), valor));
            }
            return r;
        } catch (Exception e) {
            throw ErrorNegocio.invalido("FILTROS_INVALIDOS", "Filtros inválidos: " + e.getMessage());
        }
    }

    private Map<String, Object> definicion(String codigo) {
        return jdbc.queryForList("SELECT codigo, nombre, descripcion, fuente, medida, filtros::text AS filtros, agrupar_por, formato, visual, roles, es_base FROM dashboard.definicion_indicador WHERE codigo = :c",
                Map.of("c", codigo)).stream().findFirst().orElseThrow(() -> ErrorNegocio.noEncontrado("INDICADOR_NO_EXISTE", "No existe el indicador " + codigo));
    }

    // ------------------------------------------------------------------ registros de origen (drill-down)
    public Map<String, Object> registros(String codigo, LocalDate desde, LocalDate hasta, String grupo) {
        Map<String, Object> d = definicion(codigo);
        verificarRoles(d);
        Periodo per = periodo(desde, hasta);
        Consulta c = consulta(d, per);
        String fuente = String.valueOf(d.get("fuente"));
        String where = c.where();
        if (grupo != null && !grupo.isBlank() && d.get("agrupar_por") != null) {
            where += " AND " + expresionGrupo(fuente, String.valueOf(d.get("agrupar_por"))) + " = :grupo";
            c.params().addValue("grupo", grupo);
        }
        List<Map<String, Object>> filas = jdbc.queryForList("SELECT * FROM dashboard." + fuente + where + " ORDER BY " + FECHA.get(fuente) + " DESC LIMIT 500", c.params());
        Map<String, Object> r = new LinkedHashMap<>();
        r.put("indicador", d.get("codigo"));
        r.put("fuente", "dashboard." + fuente);
        r.put("consultaSql", "SELECT * FROM dashboard." + fuente + where.replace(":desde", "'" + per.desde() + "'").replace(":hasta", "'" + per.hasta() + "'"));
        r.put("registros", filas);
        r.put("cantidad", filas.size());
        return r;
    }

    // ------------------------------------------------------------------ conciliación con el módulo dueño
    public Map<String, Object> conciliacion(String codigo, LocalDate desde, LocalDate hasta) {
        Map<String, Object> d = definicion(codigo);
        verificarRoles(d);
        Periodo per = periodo(desde, hasta);
        String fuente = String.valueOf(d.get("fuente"));
        Map<String, Object> r = new LinkedHashMap<>();
        r.put("indicador", codigo);
        r.put("periodo", Map.of("desde", per.dDesde().toString(), "hasta", per.dHasta().toString()));
        switch (fuente) {
            case "hechos_ventas" -> {
                List<GestionPedidos.VentaConfirmada> origen = pedidos.ventasConfirmadas(per.desde(), per.hasta()).stream()
                        .filter(v -> !"CANCELADO".equals(v.estado())).toList();
                List<Map<String, Object>> hechos = jdbc.queryForList("SELECT pedido_id, codigo_pedido, monto FROM dashboard.hechos_ventas WHERE confirmado_en >= :d AND confirmado_en < :h AND anulado_en IS NULL",
                        Map.of("d", per.desde(), "h", per.hasta()));
                Set<String> enOrigen = origen.stream().map(GestionPedidos.VentaConfirmada::codigo).collect(Collectors.toSet());
                Set<String> enDashboard = hechos.stream().map(m -> String.valueOf(m.get("codigo_pedido"))).collect(Collectors.toSet());
                r.put("moduloFuente", "M2 Pedidos (GestionPedidos.ventasConfirmadas)");
                r.put("pedidosEnFuente", enOrigen.size());
                r.put("montoEnFuente", origen.stream().map(GestionPedidos.VentaConfirmada::total).reduce(BigDecimal.ZERO, BigDecimal::add));
                r.put("pedidosEnDashboard", enDashboard.size());
                r.put("montoEnDashboard", hechos.stream().map(m -> (BigDecimal) m.get("monto")).reduce(BigDecimal.ZERO, BigDecimal::add));
                r.put("faltanEnDashboard", enOrigen.stream().filter(x -> !enDashboard.contains(x)).sorted().toList());
                r.put("sobranEnDashboard", enDashboard.stream().filter(x -> !enOrigen.contains(x)).sorted().toList());
                r.put("coincide", enOrigen.equals(enDashboard));
            }
            case "hechos_pedidos" -> {
                Map<String, Long> origen = new TreeMap<>(pedidos.pedidosPorEstado(per.desde(), per.hasta()));
                Map<String, Long> panel = new TreeMap<>();
                jdbc.query("SELECT estado, count(*) FROM dashboard.hechos_pedidos WHERE creado_en >= :d AND creado_en < :h GROUP BY estado",
                        Map.of("d", per.desde(), "h", per.hasta()), rs -> {
                            panel.put(rs.getString(1), rs.getLong(2));
                        });
                r.put("moduloFuente", "M2 Pedidos (GestionPedidos.pedidosPorEstado)");
                r.put("porEstadoEnFuente", origen);
                r.put("porEstadoEnDashboard", panel);
                r.put("coincide", origen.equals(panel));
            }
            case "hechos_casos" -> {
                Map<String, Long> origen = new TreeMap<>();
                for (ConsultaCasos.CasoRegistrado c : casos.casosRegistrados(per.desde(), per.hasta())) origen.merge(c.tipo(), 1L, Long::sum);
                Map<String, Long> panel = new TreeMap<>();
                jdbc.query("SELECT tipo, count(*) FROM dashboard.hechos_casos WHERE registrado_en >= :d AND registrado_en < :h GROUP BY tipo",
                        Map.of("d", per.desde(), "h", per.hasta()), rs -> {
                            panel.put(rs.getString(1), rs.getLong(2));
                        });
                r.put("moduloFuente", "M3 Atención (ConsultaCasos.casosRegistrados)");
                r.put("porTipoEnFuente", origen);
                r.put("porTipoEnDashboard", panel);
                r.put("coincide", origen.equals(panel));
            }
            default -> {
                r.put("moduloFuente", "CRM");
                r.put("coincide", null);
                r.put("nota", "Conciliación no implementada para esta fuente; use los registros de origen.");
            }
        }
        return r;
    }

    // ------------------------------------------------------------------ ESC-ND-09
    public List<Map<String, Object>> definiciones() {
        return jdbc.queryForList("SELECT codigo, nombre, descripcion, fuente, medida, filtros::text AS filtros, agrupar_por, formato, visual, roles, orden, es_base, activo, creado_por, creado_en "
                + "FROM dashboard.definicion_indicador ORDER BY orden, codigo", Map.of());
    }

    @Transactional
    public Map<String, Object> crearIndicador(SolicitudIndicador s) {
        validarFuenteMedida(s.fuente(), s.medida());
        String filtros;
        try {
            filtros = om.writeValueAsString(s.filtros() == null ? List.of() : s.filtros());
        } catch (Exception e) {
            throw ErrorNegocio.invalido("FILTROS_INVALIDOS", e.getMessage());
        }
        Map<String, Object> borrador = new HashMap<>();
        borrador.put("codigo", s.codigo());
        borrador.put("fuente", s.fuente());
        borrador.put("medida", s.medida());
        borrador.put("filtros", filtros);
        borrador.put("agrupar_por", s.agruparPor() == null || s.agruparPor().isBlank() ? null : s.agruparPor());
        Periodo per = periodo(null, null);
        Object prueba = borrador.get("agrupar_por") == null ? valor(borrador, per) : serie(borrador, per); // valida la definición antes de guardar
        Integer orden = jdbc.queryForObject("SELECT coalesce(max(orden), 100) + 10 FROM dashboard.definicion_indicador", Map.of(), Integer.class);
        jdbc.update("INSERT INTO dashboard.definicion_indicador (codigo, nombre, descripcion, fuente, medida, filtros, agrupar_por, formato, visual, orden, es_base, creado_por) "
                        + "VALUES (:c, :n, :d, :f, :m, CAST(:fi AS jsonb), :g, :fo, :v, :o, false, :u)",
                new MapSqlParameterSource("c", s.codigo()).addValue("n", s.nombre()).addValue("d", s.descripcion()).addValue("f", s.fuente())
                        .addValue("m", s.medida()).addValue("fi", filtros).addValue("g", borrador.get("agrupar_por"))
                        .addValue("fo", s.formato() == null ? "numero" : s.formato()).addValue("v", s.visual() == null ? "kpi" : s.visual())
                        .addValue("o", orden).addValue("u", UsuarioActual.nombre()));
        Map<String, Object> r = new LinkedHashMap<>();
        r.put("codigo", s.codigo());
        r.put("valorActual", prueba);
        r.put("creadoPor", UsuarioActual.nombre());
        r.put("nota", "Indicador agregado por configuración: no se modificó código ni se redesplegó; los indicadores base no cambian.");
        return r;
    }

    @Transactional
    public Map<String, Object> activar(String codigo, boolean activo) {
        Map<String, Object> d = definicion(codigo);
        if (Boolean.TRUE.equals(d.get("es_base")) && !activo) throw ErrorNegocio.conflicto("INDICADOR_BASE", "Los indicadores base no se desactivan desde la demo");
        jdbc.update("UPDATE dashboard.definicion_indicador SET activo = :a WHERE codigo = :c", Map.of("a", activo, "c", codigo));
        return Map.of("codigo", codigo, "activo", activo);
    }

    private void verificarRoles(Map<String, Object> d) {
        Set<String> permitidos = Set.of(String.valueOf(d.get("roles")).split(","));
        if (permitidos.stream().noneMatch(UsuarioActual.roles()::contains)) {
            throw new org.springframework.security.access.AccessDeniedException("Indicador restringido: " + d.get("codigo"));
        }
    }
}
