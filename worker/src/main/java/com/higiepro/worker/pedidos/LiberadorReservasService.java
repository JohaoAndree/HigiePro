package com.higiepro.worker.pedidos;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.higiepro.worker.comun.Parametros;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

import java.time.OffsetDateTime;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * LiberadorReservasService (7.2 §4): cancela pedidos web PENDIENTE_PAGO vencidos (30 min, propuesto) y devuelve sus
 * unidades de forma atómica. Corre mediante cron configurado en higiepro.reservas.cron (cada 1 min por defecto).
 */
@Service
public class LiberadorReservasService {
    private static final Logger log = LoggerFactory.getLogger(LiberadorReservasService.class);
    private final JdbcTemplate jdbc;
    private final ObjectMapper om;
    private final Parametros parametros;
    private final TransactionTemplate tx;
    private final double relojFactor;

    public LiberadorReservasService(JdbcTemplate jdbc, ObjectMapper om, Parametros parametros,
                                    PlatformTransactionManager tm,
                                    @Value("${higiepro.reloj.factor:1}") double relojFactor) {
        this.jdbc = jdbc;
        this.om = om;
        this.parametros = parametros;
        this.tx = new TransactionTemplate(tm);
        this.relojFactor = Math.max(1.0, relojFactor);
    }

    @Scheduled(cron = "${higiepro.reservas.cron:0 * * * * *}")
    public void tic() {
        List<Long> vencidos = jdbc.queryForList("SELECT id FROM pedidos.pedido WHERE estado = 'PENDIENTE_PAGO' AND vence_pago_en <= clock_timestamp() ORDER BY vence_pago_en LIMIT 20", Long.class);
        for (Long id : vencidos) {
            try {
                liberar(id);
            } catch (RuntimeException e) {
                log.warn("No se pudo liberar el pedido {}: {}", id, e.getMessage());
            }
        }
    }

    void liberar(long id) {
        tx.executeWithoutResult(st -> {
            List<Map<String, Object>> filas = jdbc.queryForList("SELECT codigo, cliente_id, cliente_nombre, tipo_cliente, canal, sede, total, estado, "
                    + "to_json(creado_en) #>> '{}' AS creado_iso FROM pedidos.pedido WHERE id = ? FOR UPDATE", id);
            if (filas.isEmpty() || !"PENDIENTE_PAGO".equals(filas.get(0).get("estado"))) return;
            Map<String, Object> p = filas.get(0);
            List<Map<String, Object>> reservas = jdbc.queryForList("UPDATE pedidos.reserva_stock SET estado = 'LIBERADA', cerrada_en = clock_timestamp(), motivo_cierre = 'Reserva web vencida sin pago' "
                    + "WHERE pedido_id = ? AND estado = 'ACTIVA' RETURNING sku, sede, cantidad", id);
            reservas.sort((a, b) -> String.valueOf(a.get("sku")).compareTo(String.valueOf(b.get("sku"))));
            for (Map<String, Object> r : reservas) {
                jdbc.update("UPDATE pedidos.stock_producto SET reservado = reservado - ? WHERE sku = ? AND sede = ?", r.get("cantidad"), r.get("sku"), r.get("sede"));
            }
            jdbc.update("UPDATE pedidos.pedido SET estado = 'CANCELADO', actualizado_en = clock_timestamp(), actualizado_por = 'worker', version = version + 1 WHERE id = ?", id);
            String motivo = "Reserva web vencida sin confirmación de pago (" + parametros.reservaWebMinutos()
                    + " min" + (relojFactor > 1 ? ", reloj ×" + relojFactor : "") + "); unidades liberadas";
            jdbc.update("INSERT INTO pedidos.historial_estado_pedido (pedido_id, estado_anterior, estado_nuevo, usuario, canal, motivo, instancia) VALUES (?, 'PENDIENTE_PAGO', 'CANCELADO', 'worker', 'SISTEMA', ?, 'worker')",
                    id, motivo);
            List<Map<String, Object>> origen = jdbc.queryForList(
                    "SELECT payload->>'correo' AS correo, payload->>'clienteNombre' AS cliente_nombre "
                            + "FROM pedidos.outbox_evento WHERE agregado_id = ? AND tipo_evento = 'PedidoRegistrado' "
                            + "ORDER BY creado_en DESC LIMIT 1",
                    String.valueOf(id));
            String correo = origen.isEmpty() ? null : (String) origen.get(0).get("correo");
            String clienteNombre = !origen.isEmpty() && origen.get(0).get("cliente_nombre") != null
                    ? (String) origen.get(0).get("cliente_nombre")
                    : String.valueOf(p.get("cliente_nombre"));

            Map<String, Object> payload = new LinkedHashMap<>();
            payload.put("pedidoId", id);
            payload.put("codigo", p.get("codigo"));
            payload.put("clienteId", p.get("cliente_id"));
            payload.put("clienteNombre", clienteNombre);
            if (correo != null && !correo.isBlank()) payload.put("correo", correo);
            payload.put("tipoCliente", p.get("tipo_cliente"));
            payload.put("canal", p.get("canal"));
            payload.put("sede", p.get("sede"));
            payload.put("total", p.get("total"));
            payload.put("estadoAnterior", "PENDIENTE_PAGO");
            payload.put("estadoNuevo", "CANCELADO");
            payload.put("motivo", motivo);
            payload.put("fechaPedido", p.get("creado_iso"));
            payload.put("fechaEvento", OffsetDateTime.now().toString());
            payload.put("usuario", "worker");
            try {
                jdbc.update("INSERT INTO pedidos.outbox_evento (id, tipo_evento, version_payload, agregado_tipo, agregado_id, payload, estado, usuario, instancia) "
                                + "VALUES (?, 'PedidoEstadoCambiado', 1, 'PEDIDO', ?, ?::jsonb, 'PENDIENTE', 'worker', 'worker')",
                        UUID.randomUUID(), String.valueOf(id), om.writeValueAsString(payload));
            } catch (Exception e) {
                throw new IllegalStateException(e);
            }
            log.info("Pedido {} cancelado por vencimiento de la reserva web; {} línea(s) liberadas", p.get("codigo"), reservas.size());
        });
    }
}
