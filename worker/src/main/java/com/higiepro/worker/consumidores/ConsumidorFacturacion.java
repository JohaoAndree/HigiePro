package com.higiepro.worker.consumidores;

import com.higiepro.worker.outbox.ConsumidorEventos;
import com.higiepro.worker.outbox.Evento;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;

import java.math.BigDecimal;

/**
 * Delega la emisión del comprobante al sistema de facturación homologado (RES-04) mediante una solicitud persistente.
 * El pedido ya está confirmado: si la facturación está caída, la venta NO se bloquea; la solicitud queda en reintento.
 */
@Component
public class ConsumidorFacturacion implements ConsumidorEventos {
    private final JdbcTemplate jdbc;

    public ConsumidorFacturacion(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    @Override public String nombre() { return "integracion-facturacion"; }
    @Override public String esquema() { return "integracion"; }
    @Override public boolean interesa(String tipo) { return "PedidoConfirmado".equals(tipo); }

    @Override
    public void procesar(Evento e) {
        if (e.esSemilla()) return; // pedidos históricos de la semilla: ya facturados
        jdbc.update("INSERT INTO integracion.solicitud_facturacion (pedido_id, pedido_codigo, evento_id, cliente_id, monto, estado, evento_creado_en) "
                        + "VALUES (?,?,?,?,?, 'PENDIENTE', ?) ON CONFLICT (pedido_id) DO NOTHING",
                e.numero("pedidoId"), e.texto("codigo"), e.id(), e.numero("clienteId"), new BigDecimal(e.texto("total")), e.creadoEn());
    }
}
