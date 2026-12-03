package com.higiepro.ecommerce.service;

import com.higiepro.comun.ErrorNegocio;
import com.higiepro.integracion.api.CatalogoMaestro;
import com.higiepro.pedidos.api.ConsultaDisponibilidad;
import com.higiepro.pedidos.api.ConsultaDisponibilidad.Disponibilidad;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.stereotype.Service;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/** Catálogo, búsqueda y detalle del canal web (RF4.1–RF4.5). */
@Service
public class ServicioCatalogo {
    private final CatalogoCache cache;
    private final ConsultaDisponibilidad disponibilidad;
    private final CatalogoMaestro maestro;
    private final NamedParameterJdbcTemplate jdbc;

    public ServicioCatalogo(CatalogoCache cache, ConsultaDisponibilidad disponibilidad, CatalogoMaestro maestro, NamedParameterJdbcTemplate jdbc) {
        this.cache = cache;
        this.disponibilidad = disponibilidad;
        this.maestro = maestro;
        this.jdbc = jdbc;
    }

    public Map<String, Object> catalogo(String q, String categoria, BigDecimal min, BigDecimal max, boolean soloStock, String sede, int pagina, int tamano) {
        CatalogoCache.PaginaBase base = cache.buscar(q, categoria, min, max, pagina, tamano);
        List<String> skus = base.items().stream().map(m -> (String) m.get("sku")).toList();
        Map<String, Disponibilidad> disp = disponibilidad.consultar(skus, sede);
        List<Map<String, Object>> items = new ArrayList<>();
        for (Map<String, Object> m : base.items()) {
            Disponibilidad d = disp.get((String) m.get("sku"));
            if (soloStock && d.disponible() <= 0) continue;
            Map<String, Object> it = new LinkedHashMap<>(m);
            it.put("disponible", Math.max(0, d.disponible()));
            it.put("indicador", d.indicador());
            items.add(it);
        }
        Map<String, Object> r = new LinkedHashMap<>();
        r.put("items", items);
        r.put("total", base.total());
        r.put("pagina", pagina);
        r.put("tamano", tamano);
        r.put("catalogoGeneradoEn", base.generadoEn());
        r.put("sede", sede);
        return r;
    }

    public List<Map<String, Object>> categorias() {
        return cache.categorias();
    }

    /** Detalle con precio vigente y disponibilidad sin caché (RF4.3–RF4.5, ESC-ECO-09). */
    public Map<String, Object> detalle(String sku, String sede) {
        Map<String, Object> pub = jdbc.queryForList("SELECT sku, nombre, descripcion, categoria, marca, presentacion, unidad, icono, precio_referencia, habilitado "
                + "FROM ecommerce.producto_publicado WHERE sku = :s", Map.of("s", sku)).stream().findFirst()
                .orElseThrow(() -> ErrorNegocio.noEncontrado("PRODUCTO_NO_EXISTE", "Producto no publicado: " + sku));
        if (!Boolean.TRUE.equals(pub.get("habilitado"))) throw ErrorNegocio.noEncontrado("PRODUCTO_NO_PUBLICADO", "El producto no está disponible en la tienda");
        CatalogoMaestro.ProductoMaestro pm = maestro.producto(sku).orElseThrow(() -> ErrorNegocio.noEncontrado("PRODUCTO_NO_EXISTE", sku));
        Disponibilidad d = disponibilidad.consultar(List.of(sku), sede).get(sku);
        Map<String, Object> r = new LinkedHashMap<>(pub);
        r.remove("habilitado");
        r.put("precioVigente", pm.precioVigente());
        r.put("precioActualizadoEn", pm.precioActualizadoEn());
        r.put("disponible", Math.max(0, d.disponible()));
        r.put("indicador", d.indicador());
        r.put("sede", sede);
        return r;
    }
}
