package com.higiepro.worker.consumidores;

import com.higiepro.worker.outbox.ConsumidorEventos;
import com.higiepro.worker.outbox.Evento;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;

import java.time.OffsetDateTime;
import java.util.Set;

/**
 * ConsumidorEventosPedidos del CRM (4.1 D2, ESC-CRM-07, C-07): asocia cada pedido y caso al historial del cliente.
 * Solo aplica el cambio si el evento es más reciente que lo ya proyectado (orden por fecha del evento).
 */
@Service
public class ConsumidorEventosPedidos implements ConsumidorEventos {
    private static final Set<String> TIPOS = Set.of("PedidoRegistrado", "PedidoConfirmado", "PedidoEstadoCambiado",
            "CasoRegistrado", "CasoEstadoCambiado", "RespuestaRegistrada");
    private final JdbcTemplate jdbc;

    public ConsumidorEventosPedidos(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    @Override public String nombre() { return "crm-historial"; }
    @Override public String esquema() { return "crm"; }
    @Override public boolean interesa(String tipo) { return TIPOS.contains(tipo); }

    @Override
    public void procesar(Evento e) {
        OffsetDateTime fechaEvento = e.fecha("fechaEvento") != null ? e.fecha("fechaEvento") : e.creadoEn();
        Long clienteId = e.numero("clienteId");
        if (e.tipo().startsWith("Pedido")) {
            String estado = switch (e.tipo()) {
                case "PedidoConfirmado" -> "CONFIRMADO";
                case "PedidoEstadoCambiado" -> e.texto("estadoNuevo");
                default -> e.texto("estado");
            };
            jdbc.update("""
                    INSERT INTO crm.pedido_cliente (pedido_id, cliente_id, codigo_pedido, canal, sede, total, estado, fecha_pedido, fecha_evento, ultimo_evento_id, evento_creado_en)
                    VALUES (?,?,?,?,?,?,?,?,?,?,?)
                    ON CONFLICT (pedido_id) DO UPDATE SET estado = EXCLUDED.estado, total = EXCLUDED.total, fecha_evento = EXCLUDED.fecha_evento,
                      ultimo_evento_id = EXCLUDED.ultimo_evento_id, evento_creado_en = EXCLUDED.evento_creado_en, actualizado_en = clock_timestamp()
                    WHERE crm.pedido_cliente.fecha_evento <= EXCLUDED.fecha_evento
                    """, e.numero("pedidoId"), clienteId, e.texto("codigo"), e.texto("canal"), e.texto("sede"),
                    new java.math.BigDecimal(e.texto("total")), estado, e.fecha("fechaPedido"), fechaEvento, e.id(), e.creadoEn());
            registrarInteraccion(e, clienteId, "Pedido " + e.texto("codigo") + " (" + e.tipo() + " → " + estado + ")", fechaEvento);
        } else {
            String estado = "CasoEstadoCambiado".equals(e.tipo()) ? e.texto("estadoNuevo") : e.texto("estado");
            jdbc.update("""
                    INSERT INTO crm.caso_cliente (caso_id, cliente_id, codigo_caso, codigo_libro, tipo_caso, estado, pedido_codigo, motivo, fecha_registro, fecha_evento, ultimo_evento_id)
                    VALUES (?,?,?,?,?,?,?,?,?,?,?)
                    ON CONFLICT (caso_id) DO UPDATE SET estado = EXCLUDED.estado, codigo_libro = coalesce(EXCLUDED.codigo_libro, crm.caso_cliente.codigo_libro),
                      fecha_evento = EXCLUDED.fecha_evento, ultimo_evento_id = EXCLUDED.ultimo_evento_id, actualizado_en = clock_timestamp()
                    WHERE crm.caso_cliente.fecha_evento <= EXCLUDED.fecha_evento
                    """, e.numero("casoId"), clienteId, e.texto("codigoCaso"), e.texto("codigoLibro"), e.texto("tipoCaso"), estado,
                    e.texto("pedidoCodigo"), e.texto("motivoDescripcion") != null ? e.texto("motivoDescripcion") : e.texto("motivo"),
                    e.fecha("fechaRegistro"), fechaEvento, e.id());
            registrarInteraccion(e, clienteId, "Caso " + e.texto("codigoCaso") + " (" + e.tipo() + " → " + estado + ")", fechaEvento);
        }
    }

    private void registrarInteraccion(Evento e, Long clienteId, String descripcion, OffsetDateTime fechaEvento) {
        if (e.esSemilla() || clienteId == null || clienteId <= 0) return;
        String desc = descripcion.length() > 1000 ? descripcion.substring(0, 1000) : descripcion;
        jdbc.update("INSERT INTO crm.interaccion_cliente (cliente_id, tipo, descripcion, usuario, canal, fecha_hora) "
                        + "VALUES (?, 'CORREO', ?, 'worker', 'SISTEMA', ?)",
                clienteId, desc, fechaEvento);
    }
}
