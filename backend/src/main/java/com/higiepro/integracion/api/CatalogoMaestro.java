package com.higiepro.integracion.api;

import java.math.BigDecimal;
import java.time.OffsetDateTime;
import java.util.Collection;
import java.util.List;
import java.util.Map;
import java.util.Optional;

/** Datos maestros de productos y precio vigente provenientes de la herramienta comercial (vía Integración). */
public interface CatalogoMaestro {

    Optional<ProductoMaestro> producto(String sku);

    Map<String, ProductoMaestro> productos(Collection<String> skus);

    List<ProductoMaestro> buscar(String texto, int limite);

    List<ProductoMaestro> actualizadosDesde(OffsetDateTime desde);

    record ProductoMaestro(String sku, String nombre, String descripcion, String categoria, String marca,
                           String presentacion, String unidad, String icono, BigDecimal precioVigente,
                           OffsetDateTime precioActualizadoEn, boolean activo) {
        public String descripcionLinea() {
            return nombre + " · " + presentacion;
        }
    }
}
