package com.higiepro.ecommerce.controller;

import com.higiepro.comun.ErrorNegocio;
import com.higiepro.ecommerce.service.CatalogoCache;
import com.higiepro.integracion.api.CatalogoMaestro;
import com.higiepro.seguridad.UsuarioActual;
import org.springframework.jdbc.core.namedparam.MapSqlParameterSource;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;
import java.util.Map;

/** T-ECO-02 (ESC-ECO-11): publicar o retirar productos de la tienda por configuración, sin desplegar. */
@RestController
@RequestMapping("/api/ecommerce/productos")
public class PublicacionController {
    private final NamedParameterJdbcTemplate jdbc;
    private final CatalogoMaestro maestro;
    private final CatalogoCache cache;

    public PublicacionController(NamedParameterJdbcTemplate jdbc, CatalogoMaestro maestro, CatalogoCache cache) {
        this.jdbc = jdbc;
        this.maestro = maestro;
        this.cache = cache;
    }

    @GetMapping
    @PreAuthorize("hasAnyRole('GERENCIA_COMERCIAL','SUPERVISOR_VENTAS','COMERCIAL')")
    public List<Map<String, Object>> listar() {
        return jdbc.queryForList("SELECT sku, nombre, categoria, presentacion, precio_referencia, habilitado, actualizado_por, actualizado_en FROM ecommerce.producto_publicado ORDER BY categoria, nombre", Map.of());
    }

    public record Publicacion(boolean habilitado) {}

    @PutMapping("/{sku}/publicacion")
    @PreAuthorize("hasAnyRole('GERENCIA_COMERCIAL','SUPERVISOR_VENTAS','DEMO_TECNICO')")
    @Transactional
    public Map<String, Object> publicar(@PathVariable String sku, @RequestBody Publicacion p) {
        CatalogoMaestro.ProductoMaestro pm = maestro.producto(sku).orElseThrow(() -> ErrorNegocio.noEncontrado("PRODUCTO_NO_EXISTE", "No existe en el maestro: " + sku));
        Map<String, Object> r = jdbc.queryForMap("""
                INSERT INTO ecommerce.producto_publicado (sku, nombre, descripcion, categoria, marca, presentacion, unidad, icono, precio_referencia, habilitado, actualizado_por)
                VALUES (:s, :n, :d, :c, :m, :p, :u, :i, :precio, :h, :usuario)
                ON CONFLICT (sku) DO UPDATE SET habilitado = EXCLUDED.habilitado, precio_referencia = EXCLUDED.precio_referencia,
                  actualizado_por = EXCLUDED.actualizado_por, actualizado_en = clock_timestamp()
                RETURNING sku, nombre, habilitado, precio_referencia, actualizado_por, actualizado_en""",
                new MapSqlParameterSource("s", sku).addValue("n", pm.nombre()).addValue("d", pm.descripcion()).addValue("c", pm.categoria())
                        .addValue("m", pm.marca()).addValue("p", pm.presentacion()).addValue("u", pm.unidad()).addValue("i", pm.icono())
                        .addValue("precio", pm.precioVigente()).addValue("h", p.habilitado()).addValue("usuario", UsuarioActual.nombre()));
        cache.invalidar();
        return r;
    }
}
