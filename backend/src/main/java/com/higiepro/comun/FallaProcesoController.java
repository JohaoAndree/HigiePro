package com.higiepro.comun;

import org.springframework.context.annotation.Profile;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.Map;

/**
 * CONTROL TÉCNICO DE LA DEMO (solo entorno local, rol DEMO_TECNICO): termina abruptamente el proceso de ESTA réplica
 * para simular una falla de proceso. Docker la reinicia por su política "restart: unless-stopped" (ESCC-04).
 */
@Profile("demo")
@RestController
public class FallaProcesoController {
    private final Instancia instancia;

    public FallaProcesoController(Instancia instancia) {
        this.instancia = instancia;
    }

    @PostMapping("/api/demo/falla-proceso")
    @PreAuthorize("hasRole('DEMO_TECNICO')")
    public Map<String, Object> fallar() {
        if (!instancia.demoHabilitada()) throw ErrorNegocio.noEncontrado("NO_DISPONIBLE", "Función técnica deshabilitada");
        Thread t = new Thread(() -> {
            try {
                Thread.sleep(300);
            } catch (InterruptedException ignored) {
                Thread.currentThread().interrupt();
            }
            Runtime.getRuntime().halt(137);
        }, "falla-simulada");
        t.setDaemon(true);
        t.start();
        return Map.of("instancia", instancia.nombre(), "accion", "El proceso de esta réplica terminará abruptamente en 300 ms (falla simulada)");
    }
}
