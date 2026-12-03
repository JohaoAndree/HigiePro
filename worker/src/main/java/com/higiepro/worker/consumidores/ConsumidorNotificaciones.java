package com.higiepro.worker.consumidores;

import com.higiepro.worker.comun.Parametros;
import com.higiepro.worker.outbox.ConsumidorEventos;
import com.higiepro.worker.outbox.Evento;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;

import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * Convierte eventos confirmados en notificaciones ENCOLADAS (RF5.1–RF5.3). UNIQUE(evento_id, canal) garantiza a lo sumo
 * una notificación por evento aunque se reprocese (ESC-ND-05). Las de la semilla no se envían.
 */
@Component
public class ConsumidorNotificaciones implements ConsumidorEventos {
    private static final Set<String> TIPOS = Set.of("PedidoConfirmado", "PedidoEstadoCambiado", "CasoRegistrado", "CasoEstadoCambiado",
            "RespuestaRegistrada", "ClienteRegistrado");
    private static final Set<String> ESTADOS_PEDIDO_RELEVANTES = Set.of("PENDIENTE_VERIFICACION", "EN_PREPARACION", "DESPACHADO", "ENTREGADO", "CANCELADO");

    private final JdbcTemplate jdbc;
    private final Parametros parametros;

    public ConsumidorNotificaciones(JdbcTemplate jdbc, Parametros parametros) {
        this.jdbc = jdbc;
        this.parametros = parametros;
    }

    @Override public String nombre() { return "notificaciones"; }
    @Override public String esquema() { return "notificaciones"; }
    @Override public boolean interesa(String tipo) { return TIPOS.contains(tipo); }

    @Override
    public void procesar(Evento e) {
        if ("ClienteRegistrado".equals(e.tipo())) {
            boolean acepta = e.payload().path("aceptaPromociones").asBoolean(false);
            jdbc.update("INSERT INTO notificaciones.preferencia_cliente (cliente_id, acepta_promociones, consentimiento_en) VALUES (?, ?, CASE WHEN ? THEN clock_timestamp() END) "
                    + "ON CONFLICT (cliente_id) DO NOTHING", e.numero("clienteId"), acepta, acepta);
        }
        if (e.esSemilla() || !relevante(e)) return;
        Long clienteId = e.numero("clienteId");
        List<Map<String, Object>> cliente = jdbc.queryForList("SELECT razon_social, correo FROM crm.cliente WHERE id = ?", clienteId);
        if (cliente.isEmpty()) return;
        List<Map<String, Object>> plantilla = jdbc.queryForList("SELECT asunto, cuerpo FROM notificaciones.plantilla_notificacion WHERE tipo = ? AND canal = 'EMAIL' AND activo", e.tipo());
        if (plantilla.isEmpty()) return;
        Map<String, String> v = variables(e, String.valueOf(cliente.get(0).get("razon_social")));
        String asunto = render(String.valueOf(plantilla.get(0).get("asunto")), v);
        String cuerpo = render(String.valueOf(plantilla.get(0).get("cuerpo")), v);
        String referencia = e.tipo().startsWith("Pedido") ? e.texto("codigo") : e.tipo().startsWith("Cliente") ? e.texto("codigo") : e.texto("codigoCaso");
        jdbc.update("INSERT INTO notificaciones.notificacion (evento_id, canal, tipo, categoria, prioridad, cliente_id, destinatario, asunto, cuerpo, referencia, estado, reloj_factor, evento_creado_en) "
                        + "VALUES (?, 'EMAIL', ?, 'TRANSACCIONAL', 1, ?, ?, ?, ?, ?, 'ENCOLADA', ?, ?) ON CONFLICT (evento_id, canal) DO NOTHING",
                e.id(), e.tipo(), clienteId, cliente.get(0).get("correo"), asunto, cuerpo.length() > 2000 ? cuerpo.substring(0, 2000) : cuerpo,
                referencia, parametros.relojFactor(), e.creadoEn());
    }

    private boolean relevante(Evento e) {
        return switch (e.tipo()) {
            case "PedidoEstadoCambiado" -> ESTADOS_PEDIDO_RELEVANTES.contains(e.texto("estadoNuevo"));
            case "CasoEstadoCambiado" -> "INCIDENCIA".equals(e.texto("tipoCaso")) || "RECLAMO".equals(e.texto("tipoCaso")) || "CERRADO".equals(e.texto("estadoNuevo"));
            default -> true;
        };
    }

    private static Map<String, String> variables(Evento e, String cliente) {
        Map<String, String> v = new HashMap<>();
        v.put("cliente", cliente);
        v.put("codigo", e.texto("codigo") != null ? e.texto("codigo") : e.texto("codigoCaso"));
        v.put("total", e.texto("total"));
        v.put("canal", e.texto("canal"));
        v.put("sede", e.texto("sede"));
        v.put("estado", e.texto("estadoNuevo") != null ? e.texto("estadoNuevo") : e.texto("estado"));
        v.put("estadoAnterior", e.texto("estadoAnterior"));
        v.put("motivo", e.texto("motivo") == null ? "" : e.texto("motivo"));
        v.put("tipo", e.texto("tipoCaso") == null ? "" : e.texto("tipoCaso").toLowerCase());
        v.put("libro", e.texto("codigoLibro") == null ? "" : "(Libro de Reclamaciones " + e.texto("codigoLibro") + ")");
        v.put("respuesta", e.texto("respuesta"));
        if (e.texto("motivoDescripcion") != null) v.put("motivo", e.texto("motivoDescripcion"));
        return v;
    }

    private static String render(String plantilla, Map<String, String> v) {
        String r = plantilla;
        for (Map.Entry<String, String> x : v.entrySet()) {
            r = r.replace("{{" + x.getKey() + "}}", x.getValue() == null ? "" : x.getValue());
        }
        return r.replaceAll("\\{\\{[a-zA-Z]+}}", "").trim();
    }
}
