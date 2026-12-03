package com.higiepro.worker.pedidos;

import com.higiepro.worker.comun.EstadoFuentes;
import com.higiepro.worker.integracion.inventario.AdaptadorInventario;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.jdbc.core.ConnectionCallback;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;

import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.util.List;
import java.util.Map;

/**
 * Sincronización periódica del stock físico desde inventario legado/WMS (trasladada del backend en R3, V-20).
 * Corre cada 5 min por defecto (higiepro.stock.sync-ms) con bloqueo consultivo PostgreSQL de sesión.
 */
@Service
public class SincronizadorStockJob {
    private static final Logger log = LoggerFactory.getLogger(SincronizadorStockJob.class);
    private static final long BLOQUEO_SYNC_STOCK = 4201L;

    private final JdbcTemplate jdbc;
    private final AdaptadorInventario inventario;
    private final EstadoFuentes fuentes;

    public SincronizadorStockJob(JdbcTemplate jdbc, AdaptadorInventario inventario, EstadoFuentes fuentes) {
        this.jdbc = jdbc;
        this.inventario = inventario;
        this.fuentes = fuentes;
    }

    @Scheduled(initialDelayString = "20000", fixedDelayString = "${higiepro.stock.sync-ms:300000}")
    public void programada() {
        jdbc.execute((ConnectionCallback<Void>) con -> {
            boolean adquirido = false;
            try (PreparedStatement lock = con.prepareStatement("SELECT pg_try_advisory_lock(?)")) {
                lock.setLong(1, BLOQUEO_SYNC_STOCK);
                try (ResultSet rs = lock.executeQuery()) {
                    adquirido = rs.next() && rs.getBoolean(1);
                }
            }
            if (!adquirido) return null;
            try {
                sincronizar();
            } catch (RuntimeException e) {
                log.warn("Sincronización de stock falló: {}", e.getMessage());
            } finally {
                try (PreparedStatement unlock = con.prepareStatement("SELECT pg_advisory_unlock(?)")) {
                    unlock.setLong(1, BLOQUEO_SYNC_STOCK);
                    unlock.execute();
                }
            }
            return null;
        });
    }

    public void sincronizar() {
        int actualizados = 0;
        int conflictos = 0;
        int fallidos = 0;
        for (String sede : List.of("LIMA", "AREQUIPA")) {
            List<String> skus = jdbc.queryForList("SELECT sku FROM pedidos.stock_producto WHERE sede = ? ORDER BY sku", String.class, sede);
            for (int i = 0; i < skus.size(); i += 100) {
                List<String> lote = skus.subList(i, Math.min(i + 100, skus.size()));
                try {
                    AdaptadorInventario.ConsultaFisico c = inventario.consultarFisico(lote, sede);
                    for (Map.Entry<String, Integer> e : c.fisicoPorSku().entrySet()) {
                        int n = aplicarFisico(e.getKey(), sede, e.getValue(), c.adaptador());
                        if (n > 0) actualizados++;
                        else conflictos++;
                    }
                } catch (Exception e) {
                    fallidos += lote.size();
                    fuentes.falla("INVENTARIO_LEGADO", "NO_DISPONIBLE", "Sync stock " + sede + ": " + e.getMessage());
                    log.warn("Error sincronizando lote de stock en {}: {}", sede, e.getMessage());
                }
            }
        }
        if (fallidos == 0) {
            fuentes.ok("INVENTARIO_LEGADO", "Sincronizados " + actualizados + " SKU (conflictos: " + conflictos + ")");
        }
    }

    private int aplicarFisico(String sku, String sede, int fisico, String fuente) {
        int n = jdbc.update("UPDATE pedidos.stock_producto SET fisico = ?, fisico_reportado = ?, sincronizado_en = clock_timestamp(), "
                        + "fuente = ?, requiere_conciliacion = false WHERE sku = ? AND sede = ? AND reservado <= ?",
                fisico, fisico, fuente, sku, sede, fisico);
        if (n == 1) return 1;
        int existe = jdbc.update("UPDATE pedidos.stock_producto SET fisico_reportado = ?, sincronizado_en = clock_timestamp(), "
                        + "fuente = ?, requiere_conciliacion = true WHERE sku = ? AND sede = ?",
                fisico, fuente, sku, sede);
        if (existe == 0) {
            jdbc.update("INSERT INTO pedidos.stock_producto (sku, sede, fisico, reservado, fisico_reportado, sincronizado_en, fuente) "
                            + "VALUES (?, ?, ?, 0, ?, clock_timestamp(), ?) ON CONFLICT (sku, sede) DO NOTHING",
                    sku, sede, fisico, fisico, fuente);
            return 1;
        }
        return 0;
    }
}
