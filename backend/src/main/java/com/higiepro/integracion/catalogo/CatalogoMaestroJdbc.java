package com.higiepro.integracion.catalogo;

import com.higiepro.integracion.api.CatalogoMaestro;
import org.springframework.jdbc.core.RowMapper;
import org.springframework.jdbc.core.namedparam.MapSqlParameterSource;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.stereotype.Component;

import java.time.OffsetDateTime;
import java.util.Collection;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

/** Lectura del maestro de productos y precios vigentes (integracion.producto). */
@Component
public class CatalogoMaestroJdbc implements CatalogoMaestro {
    private static final String COLUMNAS = "sku, nombre, descripcion, categoria, marca, presentacion, unidad, icono, precio_vigente, precio_actualizado_en, activo";
    private static final RowMapper<ProductoMaestro> MAPEO = (rs, i) -> new ProductoMaestro(
            rs.getString("sku"), rs.getString("nombre"), rs.getString("descripcion"), rs.getString("categoria"),
            rs.getString("marca"), rs.getString("presentacion"), rs.getString("unidad"), rs.getString("icono"),
            rs.getBigDecimal("precio_vigente"), rs.getObject("precio_actualizado_en", OffsetDateTime.class), rs.getBoolean("activo"));

    private final NamedParameterJdbcTemplate jdbc;

    public CatalogoMaestroJdbc(NamedParameterJdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    @Override
    public Optional<ProductoMaestro> producto(String sku) {
        return jdbc.query("SELECT " + COLUMNAS + " FROM integracion.producto WHERE sku = :sku", Map.of("sku", sku), MAPEO).stream().findFirst();
    }

    @Override
    public Map<String, ProductoMaestro> productos(Collection<String> skus) {
        Map<String, ProductoMaestro> r = new HashMap<>();
        if (skus == null || skus.isEmpty()) return r;
        jdbc.query("SELECT " + COLUMNAS + " FROM integracion.producto WHERE sku IN (:skus)", Map.of("skus", skus), MAPEO)
                .forEach(p -> r.put(p.sku(), p));
        return r;
    }

    @Override
    public List<ProductoMaestro> buscar(String texto, int limite) {
        MapSqlParameterSource p = new MapSqlParameterSource("limite", limite);
        String where = "activo";
        if (texto != null && !texto.isBlank()) {
            where += " AND (sku ILIKE :t OR nombre ILIKE :t OR categoria ILIKE :t)";
            p.addValue("t", "%" + texto.trim() + "%");
        }
        return jdbc.query("SELECT " + COLUMNAS + " FROM integracion.producto WHERE " + where + " ORDER BY nombre LIMIT :limite", p, MAPEO);
    }

    @Override
    public List<ProductoMaestro> actualizadosDesde(OffsetDateTime desde) {
        return jdbc.query("SELECT " + COLUMNAS + " FROM integracion.producto WHERE precio_actualizado_en > :d", Map.of("d", desde), MAPEO);
    }
}
