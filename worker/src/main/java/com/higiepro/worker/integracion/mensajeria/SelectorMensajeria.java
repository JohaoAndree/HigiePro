package com.higiepro.worker.integracion.mensajeria;

import com.higiepro.worker.comun.Parametros;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

import java.util.List;
import java.util.Map;
import java.util.function.Function;
import java.util.stream.Collectors;

/** Elige el adaptador de mensajería activo (SMTP por defecto o simulador A/B según integracion.config_proveedor). */
@Component
public class SelectorMensajeria {
    private final Map<String, PuertoMensajeria> adaptadores;
    private final Parametros parametros;
    private final String modo;

    public SelectorMensajeria(List<PuertoMensajeria> lista, Parametros parametros,
                              @Value("${higiepro.mensajeria.modo:smtp}") String modo) {
        this.adaptadores = lista.stream().collect(Collectors.toMap(PuertoMensajeria::nombre, Function.identity()));
        this.parametros = parametros;
        this.modo = modo;
    }

    public PuertoMensajeria activo() {
        if ("smtp".equalsIgnoreCase(modo) && adaptadores.containsKey("SMTP")) {
            return adaptadores.get("SMTP");
        }
        String nombre = parametros.adaptadorActivo("MENSAJERIA");
        return adaptadores.getOrDefault(nombre == null ? "MENSAJERIA_A" : nombre, adaptadores.get("MENSAJERIA_A"));
    }
}
