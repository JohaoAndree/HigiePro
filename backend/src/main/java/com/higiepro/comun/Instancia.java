package com.higiepro.comun;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

import java.time.Instant;

/** Identifica la réplica que atiende la solicitud (cabecera X-Instancia, T-ECO-01). */
@Component
public class Instancia {
    private final String nombre;
    private final Instant inicio = Instant.now();
    private final boolean demoHabilitada;

    public Instancia(@Value("${higiepro.instancia}") String nombre,
                     @Value("${higiepro.demo.habilitada:false}") boolean demoHabilitada) {
        this.nombre = nombre;
        this.demoHabilitada = demoHabilitada;
    }

    public String nombre() { return nombre; }
    public Instant inicio() { return inicio; }
    public boolean demoHabilitada() { return demoHabilitada; }
}
