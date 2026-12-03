package com.higiepro.integracion.api;

import java.util.List;
import java.util.Map;

/**
 * Puerto de dominio hacia el inventario físico (RES-05, RES-09, ESCC-11, ESCC-17).
 * Los módulos de negocio dependen solo de esta interfaz; los adaptadores concretos viven en
 * com.higiepro.integracion.inventario y se eligen por configuración (integracion.config_proveedor).
 */
public interface PuertoInventario {

    /** Consulta el stock físico vigente. Lanza InventarioNoDisponibleException ante timeout (2 s), error, bulkhead lleno o circuito abierto. */
    ConsultaFisico consultarFisico(List<String> skus, String sede);

    /** Informa una salida física de almacén (despacho). Mejor esfuerzo: no bloquea el flujo de negocio. */
    void registrarSalida(String sku, String sede, int cantidad, String referencia);

    EstadoAdaptador estado();

    record ConsultaFisico(Map<String, Integer> fisicoPorSku, List<String> noEncontrados, String adaptador,
                          long duracionMs, String instancia) {}

    record EstadoAdaptador(String adaptadorActivo, String circuito, int enCurso, int maximoObservado,
                           int limiteBulkhead, long llamadas, long fallos, long rechazadasBulkhead, long timeoutMs) {}

    class InventarioNoDisponibleException extends RuntimeException {
        private final String resultado;
        private final String adaptador;
        private final long duracionMs;

        public InventarioNoDisponibleException(String resultado, String mensaje, String adaptador, long duracionMs) {
            super(mensaje);
            this.resultado = resultado;
            this.adaptador = adaptador;
            this.duracionMs = duracionMs;
        }

        public String resultado() { return resultado; }
        public String adaptador() { return adaptador; }
        public long duracionMs() { return duracionMs; }
    }
}
