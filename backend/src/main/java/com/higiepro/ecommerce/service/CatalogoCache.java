package com.higiepro.ecommerce.service;

import org.springframework.cache.annotation.CacheEvict;
import org.springframework.cache.annotation.Cacheable;
import org.springframework.jdbc.core.namedparam.MapSqlParameterSource;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.stereotype.Component;

import java.math.BigDecimal;
import java.time.OffsetDateTime;
import java.util.List;
import java.util.Map;

/**
 * Parte CACHEABLE del catálogo (modelo de lectura ecommerce.producto_publicado). El precio vigente y la
 * disponibilidad NO se cachean: se consultan a su fuente en cada solicitud (4.4 D4).
 */
@Component
public class CatalogoCache {
    public record PaginaBase(List<Map<String, Object>> items, long total, OffsetDateTime generadoEn) {}

    private final NamedParameterJdbcTemplate jdbc;

    public CatalogoCache(NamedParameterJdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    @Cacheable(cacheNames = "catalogo", key = "#q + '|' + #categoria + '|' + #min + '|' + #max + '|' + #pagina + '|' + #tamano")
    public PaginaBase buscar(String q, String categoria, BigDecimal min, BigDecimal max, int pagina, int tamano) {
        StringBuilder w = new StringBuilder(" WHERE habilitado");
        MapSqlParameterSource p = new MapSqlParameterSource();
        if (q != null && !q.isBlank()) {
            w.append(" AND (nombre ILIKE :q OR categoria ILIKE :q OR sku ILIKE :q OR descripcion ILIKE :q)");
            p.addValue("q", "%" + q.trim() + "%");
        }
        if (categoria != null && !categoria.isBlank()) { w.append(" AND categoria = :cat"); p.addValue("cat", categoria); }
        if (min != null) { w.append(" AND precio_referencia >= :min"); p.addValue("min", min); }
        if (max != null) { w.append(" AND precio_referencia <= :max"); p.addValue("max", max); }
        Long total = jdbc.queryForObject("SELECT count(*) FROM ecommerce.producto_publicado" + w, p, Long.class);
        p.addValue("lim", tamano).addValue("off", pagina * tamano);
        List<Map<String, Object>> items = jdbc.queryForList("SELECT sku, nombre, descripcion, categoria, marca, presentacion, unidad, icono, precio_referencia "
                + "FROM ecommerce.producto_publicado" + w + " ORDER BY categoria, nombre LIMIT :lim OFFSET :off", p);
        return new PaginaBase(items, total == null ? 0 : total, OffsetDateTime.now());
    }

    @Cacheable(cacheNames = "categorias")
    public List<Map<String, Object>> categorias() {
        return jdbc.queryForList("SELECT categoria, count(*) AS productos FROM ecommerce.producto_publicado WHERE habilitado GROUP BY categoria ORDER BY categoria", Map.of());
    }

    @CacheEvict(cacheNames = {"catalogo", "categorias"}, allEntries = true)
    public void invalidar() {
        // Invalida solo la caché de ESTA réplica; la otra vence por TTL (≤ 60 s, ESC-ECO-11 exige ≤ 5 min).
    }
}
