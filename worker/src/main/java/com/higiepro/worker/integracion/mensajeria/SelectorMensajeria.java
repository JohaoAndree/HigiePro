package com.higiepro.worker.integracion.mensajeria;

import com.higiepro.worker.comun.Parametros;
import org.springframework.stereotype.Component;

import java.util.List;
import java.util.Map;
import java.util.function.Function;
import java.util.stream.Collectors;

/** Elige el adaptador de mensajería activo según integracion.config_proveedor (cambio en ejecución, sin redesplegar). */
@Component
public class SelectorMensajeria {
    private final Map<String, PuertoMensajeria> adaptadores;
    private final Parametros parametros;

    public SelectorMensajeria(List<PuertoMensajeria> lista, Parametros parametros) {
        this.adaptadores = lista.stream().collect(Collectors.toMap(PuertoMensajeria::nombre, Function.identity()));
        this.parametros = parametros;
    }

    public PuertoMensajeria activo() {
        String nombre = parametros.adaptadorActivo("MENSAJERIA");
        return adaptadores.getOrDefault(nombre == null ? "MENSAJERIA_A" : nombre, adaptadores.get("MENSAJERIA_A"));
    }
}
