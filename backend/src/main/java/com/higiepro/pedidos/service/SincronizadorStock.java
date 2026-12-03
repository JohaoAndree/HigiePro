package com.higiepro.pedidos.service;

import com.higiepro.integracion.api.PuertoInventario;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Sincronización periódica del stock físico (4.2 D2: cada 5 min, valor propuesto por validar) en lotes de 100 SKU.
 * Un bloqueo consultivo de PostgreSQL evita que ambas réplicas sincronicen a la vez.
 */
@Component
public class SincronizadorStock {
    private static final Logger log = LoggerFactory.getLogger(SincronizadorStock.class);
    private final JdbcTemplate jdbc;
    private final PuertoInventario inventario;
    private final StockRepositorio stock;
    private final com.higiepro.comun.BloqueoConsultivo bloqueo;
    private volatile Map<String, Object> ultimo = Map.of();

    public SincronizadorStock(JdbcTemplate jdbc, PuertoInventario inventario, StockRepositorio stock, com.higiepro.comun.BloqueoConsultivo bloqueo) {
        this.jdbc = jdbc;
        this.inventario = inventario;
        this.stock = stock;
        this.bloqueo = bloqueo;
    }

    @Scheduled(initialDelayString = "20000", fixedDelayString = "${higiepro.inventario.sync-ms}")
    public void programada() {
        bloqueo.ejecutar(4201, () -> {
            try {
                sincronizar(null, null);
            } catch (RuntimeException e) {
                log.warn("Sincronización de stock falló: {}", e.getMessage());
            }
        });
    }

    /** Sincroniza todos los SKU (o los indicados). Devuelve un resumen verificable. */
    public Map<String, Object> sincronizar(List<String> skusSolicitados, String sedeSolicitada) {
        long t0 = System.currentTimeMillis();
        Map<String, Object> resumen = new LinkedHashMap<>();
        int actualizados = 0, creados = 0, conflictos = 0, fallidos = 0;
        List<String> errores = new ArrayList<>();
        for (String sede : sedeSolicitada == null ? List.of("LIMA", "AREQUIPA") : List.of(sedeSolicitada)) {
            List<String> skus = skusSolicitados != null && !skusSolicitados.isEmpty() ? skusSolicitados
                    : jdbc.queryForList("SELECT sku FROM pedidos.stock_producto WHERE sede = ? ORDER BY sku", String.class, sede);
            for (int i = 0; i < skus.size(); i += 100) {
                List<String> lote = skus.subList(i, Math.min(i + 100, skus.size()));
                try {
                    PuertoInventario.ConsultaFisico c = inventario.consultarFisico(lote, sede);
                    for (Map.Entry<String, Integer> e : c.fisicoPorSku().entrySet()) {
                        switch (stock.aplicarFisico(e.getKey(), sede, e.getValue(), c.adaptador())) {
                            case ACTUALIZADO -> actualizados++;
                            case CREADO -> creados++;
                            case CONFLICTO -> conflictos++;
                        }
                    }
                } catch (PuertoInventario.InventarioNoDisponibleException e) {
                    fallidos += lote.size();
                    errores.add(sede + ": " + e.resultado() + " " + e.getMessage());
                }
            }
        }
        resumen.put("actualizados", actualizados);
        resumen.put("creados", creados);
        resumen.put("conflictosConciliacion", conflictos);
        resumen.put("noSincronizados", fallidos);
        resumen.put("errores", errores);
        resumen.put("duracionMs", System.currentTimeMillis() - t0);
        resumen.put("ejecutadoEn", java.time.OffsetDateTime.now().toString());
        ultimo = resumen;
        return resumen;
    }

    public Map<String, Object> ultimo() {
        return ultimo;
    }
}
