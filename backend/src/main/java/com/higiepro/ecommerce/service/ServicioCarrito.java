package com.higiepro.ecommerce.service;

import com.higiepro.comun.ErrorNegocio;
import com.higiepro.integracion.api.CatalogoMaestro;
import com.higiepro.integracion.api.CatalogoMaestro.ProductoMaestro;
import com.higiepro.pedidos.api.ConsultaDisponibilidad;
import com.higiepro.pedidos.api.ConsultaDisponibilidad.Disponibilidad;
import org.springframework.jdbc.core.namedparam.MapSqlParameterSource;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.OffsetDateTime;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Carrito persistente (T-ECO-09) y resumen revalidado (RF4.8, ESC-ECO-05): el resumen siempre relee precio
 * vigente y disponibilidad, y marca cualquier diferencia frente a lo que el cliente vio al agregar.
 */
@Service
public class ServicioCarrito {
    private static final BigDecimal IGV = new BigDecimal("1.18");
    private final NamedParameterJdbcTemplate jdbc;
    private final CatalogoMaestro maestro;
    private final ConsultaDisponibilidad disponibilidad;

    public ServicioCarrito(NamedParameterJdbcTemplate jdbc, CatalogoMaestro maestro, ConsultaDisponibilidad disponibilidad) {
        this.jdbc = jdbc;
        this.maestro = maestro;
        this.disponibilidad = disponibilidad;
    }

    @Transactional
    public Map<String, Object> fijarCantidad(long clienteId, String sku, int cantidad, String sede) {
        if (cantidad <= 0) throw ErrorNegocio.invalido("CANTIDAD_INVALIDA", "La cantidad debe ser mayor a cero");
        Boolean publicado = jdbc.queryForList("SELECT habilitado FROM ecommerce.producto_publicado WHERE sku = :s", Map.of("s", sku), Boolean.class).stream().findFirst().orElse(false);
        if (!Boolean.TRUE.equals(publicado)) throw ErrorNegocio.invalido("PRODUCTO_NO_PUBLICADO", "El producto no está habilitado para la venta web");
        ProductoMaestro pm = maestro.producto(sku).orElseThrow(() -> ErrorNegocio.invalido("PRODUCTO_NO_EXISTE", sku));
        Disponibilidad d = disponibilidad.consultar(List.of(sku), sede).get(sku);
        if (cantidad > d.disponible()) {
            throw ErrorNegocio.conflicto("CANTIDAD_SUPERA_DISPONIBLE", "Solo hay " + Math.max(0, d.disponible()) + " " + pm.unidad() + "(s) disponibles de " + pm.nombre(),
                    Map.of("sku", sku, "disponible", Math.max(0, d.disponible())));
        }
        Long carritoId = jdbc.queryForObject(
                "INSERT INTO ecommerce.carrito (cliente_id) VALUES (:c) "
                        + "ON CONFLICT (cliente_id) DO UPDATE SET actualizado_en = clock_timestamp() RETURNING id",
                Map.of("c", clienteId), Long.class);
        jdbc.update("INSERT INTO ecommerce.item_carrito (carrito_id, cliente_id, sku, cantidad, precio_visto) VALUES (:cid, :c, :s, :q, :p) "
                        + "ON CONFLICT (cliente_id, sku) DO UPDATE SET carrito_id = EXCLUDED.carrito_id, cantidad = EXCLUDED.cantidad, "
                        + "precio_visto = EXCLUDED.precio_visto, actualizado_en = clock_timestamp()",
                new MapSqlParameterSource("cid", carritoId).addValue("c", clienteId).addValue("s", sku).addValue("q", cantidad).addValue("p", pm.precioVigente()));
        return ver(clienteId, sede);
    }

    @Transactional
    public Map<String, Object> quitar(long clienteId, String sku, String sede) {
        jdbc.update("DELETE FROM ecommerce.item_carrito WHERE cliente_id = :c AND sku = :s", Map.of("c", clienteId, "s", sku));
        jdbc.update("UPDATE ecommerce.carrito SET actualizado_en = clock_timestamp() WHERE cliente_id = :c", Map.of("c", clienteId));
        return ver(clienteId, sede);
    }

    @Transactional
    public void vaciar(long clienteId) {
        jdbc.update("DELETE FROM ecommerce.item_carrito WHERE cliente_id = :c", Map.of("c", clienteId));
        jdbc.update("UPDATE ecommerce.carrito SET actualizado_en = clock_timestamp() WHERE cliente_id = :c", Map.of("c", clienteId));
    }

    /** Carrito con precio vigente y disponibilidad recalculados en el servidor (nunca confía en el navegador). */
    public Map<String, Object> ver(long clienteId, String sede) {
        List<Map<String, Object>> filas = jdbc.queryForList("SELECT i.sku, i.cantidad, i.precio_visto, i.agregado_en, i.actualizado_en, p.nombre, p.presentacion, p.unidad, p.icono "
                + "FROM ecommerce.item_carrito i JOIN ecommerce.producto_publicado p ON p.sku = i.sku WHERE i.cliente_id = :c ORDER BY i.agregado_en", Map.of("c", clienteId));
        List<String> skus = filas.stream().map(f -> (String) f.get("sku")).toList();
        Map<String, ProductoMaestro> maestros = maestro.productos(skus);
        Map<String, Disponibilidad> disp = disponibilidad.consultar(skus, sede);
        List<Map<String, Object>> items = new ArrayList<>();
        BigDecimal total = BigDecimal.ZERO;
        int alertas = 0;
        for (Map<String, Object> f : filas) {
            String sku = (String) f.get("sku");
            int cantidad = ((Number) f.get("cantidad")).intValue();
            BigDecimal visto = (BigDecimal) f.get("precio_visto");
            ProductoMaestro pm = maestros.get(sku);
            BigDecimal vigente = pm == null ? visto : pm.precioVigente();
            Disponibilidad d = disp.get(sku);
            boolean precioCambio = vigente.compareTo(visto) != 0;
            boolean stockInsuficiente = cantidad > d.disponible();
            if (precioCambio || stockInsuficiente) alertas++;
            BigDecimal subtotal = vigente.multiply(BigDecimal.valueOf(cantidad)).setScale(2, RoundingMode.HALF_UP);
            total = total.add(subtotal);
            Map<String, Object> it = new LinkedHashMap<>();
            it.put("sku", sku);
            it.put("nombre", f.get("nombre"));
            it.put("presentacion", f.get("presentacion"));
            it.put("unidad", f.get("unidad"));
            it.put("icono", f.get("icono"));
            it.put("cantidad", cantidad);
            it.put("precioVisto", visto);
            it.put("precioVigente", vigente);
            it.put("subtotal", subtotal);
            it.put("disponible", Math.max(0, d.disponible()));
            it.put("indicador", d.indicador());
            it.put("precioCambio", precioCambio);
            it.put("stockInsuficiente", stockInsuficiente);
            items.add(it);
        }
        BigDecimal base = total.divide(IGV, 2, RoundingMode.HALF_UP);
        Map<String, Object> r = new LinkedHashMap<>();
        r.put("clienteId", clienteId);
        r.put("sede", sede);
        r.put("items", items);
        r.put("subtotalSinIgv", base);
        r.put("igv", total.subtract(base));
        r.put("total", total);
        r.put("envio", BigDecimal.ZERO);
        r.put("alertas", alertas);
        r.put("requiereRevision", alertas > 0);
        r.put("revalidadoEn", OffsetDateTime.now());
        return r;
    }
}
