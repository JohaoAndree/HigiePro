package com.higiepro.pedidos.service;

import com.higiepro.clientes.api.ConsultaClientes;
import com.higiepro.comun.Outbox;
import com.higiepro.integracion.api.PuertoInventario;
import com.higiepro.pedidos.domain.DetallePedido;
import com.higiepro.pedidos.domain.EstadoPedido;
import com.higiepro.pedidos.domain.Pedido;
import com.higiepro.pedidos.domain.PedidoRepositorio;
import jakarta.persistence.EntityManager;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

import java.time.OffsetDateTime;
import java.util.List;
import java.util.Map;

/**
 * Concilia los pedidos aceptados en modo degradado (PENDIENTE_VERIFICACION) cuando el inventario se recupera
 * (5.2: "se concilia al restablecerse la conexión"). Si el físico respalda la reserva → CONFIRMADO; si no → CANCELADO.
 */
@Component
public class ConciliadorVerificacion {
    private static final Logger log = LoggerFactory.getLogger(ConciliadorVerificacion.class);
    private final JdbcTemplate jdbc;
    private final PedidoRepositorio repo;
    private final EntityManager em;
    private final PuertoInventario inventario;
    private final ReservaStockService stock;
    private final HistorialPedidos historial;
    private final Outbox outbox;
    private final ServicioPedidos pedidos;
    private final ConsultaClientes clientes;
    private final TransactionTemplate tx;
    private final com.higiepro.comun.BloqueoConsultivo bloqueo;

    public ConciliadorVerificacion(JdbcTemplate jdbc, PedidoRepositorio repo, EntityManager em, PuertoInventario inventario, ReservaStockService stock,
                                   HistorialPedidos historial, Outbox outbox, ServicioPedidos pedidos, ConsultaClientes clientes,
                                   PlatformTransactionManager tm, com.higiepro.comun.BloqueoConsultivo bloqueo) {
        this.bloqueo = bloqueo;
        this.jdbc = jdbc;
        this.repo = repo;
        this.em = em;
        this.inventario = inventario;
        this.stock = stock;
        this.historial = historial;
        this.outbox = outbox;
        this.pedidos = pedidos;
        this.clientes = clientes;
        this.tx = new TransactionTemplate(tm);
    }

    @Scheduled(initialDelay = 30_000, fixedDelay = 15_000)
    public void conciliar() {
        List<Long> ids = jdbc.queryForList("SELECT id FROM pedidos.pedido WHERE estado = 'PENDIENTE_VERIFICACION' ORDER BY actualizado_en LIMIT 20", Long.class);
        if (ids.isEmpty()) return;
        bloqueo.ejecutar(4202, () -> {
            for (Long id : ids) {
                try {
                    conciliarUno(id);
                } catch (PuertoInventario.InventarioNoDisponibleException e) {
                    return; // el inventario sigue caído: se reintenta en el siguiente ciclo
                } catch (RuntimeException e) {
                    log.warn("No se pudo conciliar el pedido {}: {}", id, e.getMessage());
                }
            }
        });
    }

    void conciliarUno(long id) {
        Map<String, Object> foto = jdbc.queryForMap("SELECT sede, cliente_id FROM pedidos.pedido WHERE id = ?", id);
        String sede = (String) foto.get("sede");
        long clienteId = ((Number) foto.get("cliente_id")).longValue();
        String correo = clientes.obtener(clienteId).map(ConsultaClientes.ClienteResumen::correo).orElse(null);
        List<String> skus = jdbc.queryForList("SELECT sku FROM pedidos.detalle_pedido WHERE pedido_id = ? ORDER BY sku", String.class, id);
        PuertoInventario.ConsultaFisico c = inventario.consultarFisico(skus, sede);
        boolean respaldado = true;
        for (String sku : skus) {
            int fisico = c.fisicoPorSku().getOrDefault(sku, 0);
            if (stock.aplicarFisico(sku, sede, fisico, c.adaptador()) == ReservaStockService.Aplicacion.CONFLICTO) respaldado = false;
        }
        final boolean ok = respaldado;
        tx.executeWithoutResult(st -> {
            Pedido p = repo.bloquear(id).orElseThrow();
            if (p.getEstado() != EstadoPedido.PENDIENTE_VERIFICACION) return;
            if (ok) {
                p.setStockVerificado(true);
                p.setConfirmadoEn(OffsetDateTime.now());
                p.cambiarEstado(EstadoPedido.CONFIRMADO, "sistema");
                em.flush();
                historial.registrar(id, EstadoPedido.PENDIENTE_VERIFICACION.name(), EstadoPedido.CONFIRMADO.name(), "sistema", "SISTEMA",
                        "Inventario recuperado: stock verificado con " + c.adaptador());
                Map<String, Object> pl = pedidos.payload(p, correo, "sistema");
                pl.put("fechaConfirmacion", p.getConfirmadoEn());
                outbox.publicar(Outbox.Esquema.pedidos, "PedidoConfirmado", "PEDIDO", id, pl, "sistema");
            } else {
                for (ReservaStockService.Reserva r : stock.cerrarReservas(id, "LIBERADA", "Inventario no respaldó la reserva")) {
                    stock.liberar(r.sku(), r.sede(), r.cantidad());
                }
                p.cambiarEstado(EstadoPedido.CANCELADO, "sistema");
                em.flush();
                historial.registrar(id, EstadoPedido.PENDIENTE_VERIFICACION.name(), EstadoPedido.CANCELADO.name(), "sistema", "SISTEMA",
                        "El inventario recuperado no respalda la reserva; se libera");
                Map<String, Object> pl = pedidos.payload(p, correo, "sistema");
                pl.put("estadoAnterior", EstadoPedido.PENDIENTE_VERIFICACION.name());
                pl.put("estadoNuevo", EstadoPedido.CANCELADO.name());
                outbox.publicar(Outbox.Esquema.pedidos, "PedidoEstadoCambiado", "PEDIDO", id, pl, "sistema");
            }
            int unidades = p.getDetalles().stream().mapToInt(DetallePedido::getCantidad).sum();
            log.info("Pedido {} conciliado: {} ({} unidades)", p.getCodigo(), p.getEstado(), unidades);
        });
    }
}
