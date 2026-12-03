package com.higiepro.integracion.inventario;

import java.time.Duration;
import java.util.List;
import java.util.Map;

/** Contrato interno que cumple cada adaptador de inventario (patrón Adapter, puertos y adaptadores). */
public interface AdaptadorInventario {
    String nombre();

    Map<String, Integer> consultar(List<String> skus, String sede, Duration timeout) throws Exception;

    void registrarSalida(String sku, String sede, int cantidad, String referencia, Duration timeout) throws Exception;
}
