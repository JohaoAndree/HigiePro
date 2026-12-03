package com.higiepro.comun;

import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RestController;

import java.time.Duration;
import java.time.Instant;
import java.util.LinkedHashMap;
import java.util.Map;

/** Información pública mínima de la réplica (sin datos de negocio). Útil para verificar el balanceo. */
@RestController
public class InfoController {
    private final Instancia instancia;
    private final Parametros parametros;

    public InfoController(Instancia instancia, Parametros parametros) {
        this.instancia = instancia;
        this.parametros = parametros;
    }

    @GetMapping("/api/info")
    public Map<String, Object> info() {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("aplicacion", "higiepro-backend");
        m.put("instancia", instancia.nombre());
        m.put("iniciadaEn", instancia.inicio().toString());
        m.put("activaSegundos", Duration.between(instancia.inicio(), Instant.now()).toSeconds());
        m.put("relojFactor", parametros.relojFactor());
        m.put("demoHabilitada", instancia.demoHabilitada());
        return m;
    }
}
