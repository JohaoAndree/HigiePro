package com.higiepro.pedidos.service;

import com.higiepro.integracion.api.PuertoInventario;
import org.springframework.stereotype.Component;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Consulta el stock físico vigente al legado ANTES de la transacción de reserva (4.2 D2 y D4) y actualiza
 * la copia local. Si el inventario no responde (≤ 2 s), devuelve "no verificado": la operación continúa con
 * la copia sincronizada y el pedido queda PENDIENTE_VERIFICACION (modo degradado, ESCC-12).
 */
@Component
public class VerificadorInventario {
    public record Verificacion(boolean verificado, String adaptador, long duracionMs, String motivo, List<String> conflictos) {
        public Map<String, Object> comoMapa() {
            Map<String, Object> m = new LinkedHashMap<>();
            m.put("verificado", verificado);
            m.put("adaptador", adaptador);
            m.put("duracionMs", duracionMs);
            if (motivo != null) m.put("motivo", motivo);
            if (!conflictos.isEmpty()) m.put("conflictos", conflictos);
            return m;
        }
    }

    private final PuertoInventario inventario;
    private final ReservaStockService stock;

    public VerificadorInventario(PuertoInventario inventario, ReservaStockService stock) {
        this.inventario = inventario;
        this.stock = stock;
    }

    public Verificacion verificar(List<String> skus, String sede) {
        try {
            PuertoInventario.ConsultaFisico c = inventario.consultarFisico(skus, sede);
            List<String> conflictos = new ArrayList<>();
            for (Map.Entry<String, Integer> e : c.fisicoPorSku().entrySet()) {
                if (stock.aplicarFisico(e.getKey(), sede, e.getValue(), c.adaptador()) == ReservaStockService.Aplicacion.CONFLICTO) {
                    conflictos.add(e.getKey());
                }
            }
            for (String noEncontrado : c.noEncontrados()) {
                if (stock.aplicarFisico(noEncontrado, sede, 0, c.adaptador()) == ReservaStockService.Aplicacion.CONFLICTO) {
                    conflictos.add(noEncontrado);
                }
            }
            return new Verificacion(true, c.adaptador(), c.duracionMs(), null, conflictos);
        } catch (PuertoInventario.InventarioNoDisponibleException e) {
            return new Verificacion(false, e.adaptador(), e.duracionMs(), e.resultado() + ": " + e.getMessage(), List.of());
        }
    }
}
