package com.higiepro.worker.consumidores;

import com.higiepro.worker.outbox.ConsumidorEventos;
import com.higiepro.worker.outbox.Evento;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;

import java.math.BigDecimal;
import java.time.OffsetDateTime;
import java.util.Set;

/** Alimenta las tablas de hechos del dashboard (4.5 D3). Cada fila conserva el evento que la originó. */
@Service
public class ProyectorDashboardService implements ConsumidorEventos {
    private static final Set<String> TIPOS = Set.of("PedidoRegistrado", "PedidoConfirmado", "PedidoEstadoCambiado",
            "CasoRegistrado", "CasoEstadoCambiado", "ClienteRegistrado");
    private final JdbcTemplate jdbc;

    public ProyectorDashboardService(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    @Override public String nombre() { return "dashboard-hechos"; }
    @Override public String esquema() { return "dashboard"; }
    @Override public boolean interesa(String tipo) { return TIPOS.contains(tipo); }

    @Override
    public void procesar(Evento e) {
        OffsetDateTime fechaEvento = e.fecha("fechaEvento") != null ? e.fecha("fechaEvento") : e.creadoEn();
        switch (e.tipo()) {
            case "PedidoConfirmado" -> {
                OffsetDateTime confirmado = e.fecha("fechaConfirmacion") != null ? e.fecha("fechaConfirmacion") : fechaEvento;
                jdbc.update("""
                        INSERT INTO dashboard.hechos_ventas (evento_id, pedido_id, codigo_pedido, cliente_id, tipo_cliente, canal, sede, monto, unidades, confirmado_en)
                        VALUES (?,?,?,?,?,?,?,?,?,?) ON CONFLICT (pedido_id) DO NOTHING
                        """, e.id(), e.numero("pedidoId"), e.texto("codigo"), e.numero("clienteId"), e.texto("tipoCliente"), e.texto("canal"),
                        e.texto("sede"), new BigDecimal(e.texto("total")), e.numero("unidades") == null ? 0 : e.numero("unidades").intValue(), confirmado);
                pedido(e, "CONFIRMADO", fechaEvento);
            }
            case "PedidoRegistrado" -> pedido(e, e.texto("estado"), fechaEvento);
            case "PedidoEstadoCambiado" -> {
                String nuevo = e.texto("estadoNuevo");
                pedido(e, nuevo, fechaEvento);
                if ("CANCELADO".equals(nuevo)) {
                    jdbc.update("UPDATE dashboard.hechos_ventas SET anulado_en = ? WHERE pedido_id = ? AND anulado_en IS NULL", fechaEvento, e.numero("pedidoId"));
                }
            }
            case "CasoRegistrado", "CasoEstadoCambiado" -> {
                String estado = "CasoEstadoCambiado".equals(e.tipo()) ? e.texto("estadoNuevo") : e.texto("estado");
                jdbc.update("""
                        INSERT INTO dashboard.hechos_casos (caso_id, codigo_caso, cliente_id, tipo, motivo, estado, registrado_en, cerrado_en, fecha_evento, ultimo_evento_id)
                        VALUES (?,?,?,?,?,?,?,?,?,?)
                        ON CONFLICT (caso_id) DO UPDATE SET estado = EXCLUDED.estado, cerrado_en = EXCLUDED.cerrado_en, fecha_evento = EXCLUDED.fecha_evento,
                          ultimo_evento_id = EXCLUDED.ultimo_evento_id, actualizado_en = clock_timestamp()
                        WHERE dashboard.hechos_casos.fecha_evento <= EXCLUDED.fecha_evento
                        """, e.numero("casoId"), e.texto("codigoCaso"), e.numero("clienteId"), e.texto("tipoCaso"), e.texto("motivo"), estado,
                        e.fecha("fechaRegistro"), "CERRADO".equals(estado) ? fechaEvento : null, fechaEvento, e.id());
            }
            case "ClienteRegistrado" -> jdbc.update("""
                    INSERT INTO dashboard.hecho_cliente (evento_id, cliente_id, tipo_cliente, ciudad, registrado_en) VALUES (?,?,?,?,?)
                    ON CONFLICT (cliente_id) DO NOTHING
                    """, e.id(), e.numero("clienteId"), e.texto("tipoCliente"), e.texto("ciudad"), e.fecha("fechaRegistro"));
            default -> { }
        }
    }

    private void pedido(Evento e, String estado, OffsetDateTime fechaEvento) {
        jdbc.update("""
                INSERT INTO dashboard.hechos_pedidos (pedido_id, codigo_pedido, cliente_id, canal, sede, estado, monto, creado_en, fecha_evento, ultimo_evento_id)
                VALUES (?,?,?,?,?,?,?,?,?,?)
                ON CONFLICT (pedido_id) DO UPDATE SET estado = EXCLUDED.estado, monto = EXCLUDED.monto, fecha_evento = EXCLUDED.fecha_evento,
                  ultimo_evento_id = EXCLUDED.ultimo_evento_id, actualizado_en = clock_timestamp()
                WHERE dashboard.hechos_pedidos.fecha_evento <= EXCLUDED.fecha_evento
                """, e.numero("pedidoId"), e.texto("codigo"), e.numero("clienteId"), e.texto("canal"), e.texto("sede"), estado,
                new BigDecimal(e.texto("total")), e.fecha("fechaPedido"), fechaEvento, e.id());
    }
}
