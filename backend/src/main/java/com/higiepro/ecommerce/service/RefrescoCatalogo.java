package com.higiepro.ecommerce.service;

import com.higiepro.integracion.api.CatalogoMaestro;
import com.higiepro.integracion.api.CatalogoMaestro.ProductoMaestro;
import org.springframework.jdbc.core.namedparam.MapSqlParameterSource;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

import java.time.OffsetDateTime;

/**
 * Actualiza el modelo de lectura del catálogo web con los cambios del maestro (4.4 D3: "actualizado por sincronización").
 * El catálogo puede atrasarse unos segundos; por eso el precio se revalida en el resumen y el checkout.
 */
@Component
public class RefrescoCatalogo {
    private final CatalogoMaestro maestro;
    private final NamedParameterJdbcTemplate jdbc;
    private volatile OffsetDateTime desde = OffsetDateTime.now().minusYears(5);

    public RefrescoCatalogo(CatalogoMaestro maestro, NamedParameterJdbcTemplate jdbc) {
        this.maestro = maestro;
        this.jdbc = jdbc;
    }

    @Scheduled(initialDelay = 15_000, fixedDelay = 30_000)
    public void refrescar() {
        OffsetDateTime inicio = OffsetDateTime.now();
        for (ProductoMaestro pm : maestro.actualizadosDesde(desde)) {
            jdbc.update("UPDATE ecommerce.producto_publicado SET nombre = :n, descripcion = :d, categoria = :c, presentacion = :p, unidad = :u, icono = :i, "
                            + "precio_referencia = :precio, actualizado_por = 'sincronizacion', actualizado_en = clock_timestamp() WHERE sku = :s AND precio_referencia <> :precio",
                    new MapSqlParameterSource("n", pm.nombre()).addValue("d", pm.descripcion()).addValue("c", pm.categoria()).addValue("p", pm.presentacion())
                            .addValue("u", pm.unidad()).addValue("i", pm.icono()).addValue("precio", pm.precioVigente()).addValue("s", pm.sku()));
        }
        desde = inicio.minusSeconds(5);
    }
}
