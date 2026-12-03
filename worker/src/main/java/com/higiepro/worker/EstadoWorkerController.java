package com.higiepro.worker;

import com.higiepro.worker.comun.Parametros;
import com.higiepro.worker.integracion.mensajeria.SelectorMensajeria;
import com.higiepro.worker.outbox.OutboxPollerService;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.LinkedHashMap;
import java.util.Map;

/** Estado interno del worker (solo red interna; lo consulta el laboratorio de la demo). */
@RestController
public class EstadoWorkerController {
    private final OutboxPollerService poller;
    private final SelectorMensajeria mensajeria;
    private final Parametros parametros;
    private final String instancia;

    public EstadoWorkerController(OutboxPollerService poller, SelectorMensajeria mensajeria, Parametros parametros, @Value("${higiepro.instancia}") String instancia) {
        this.poller = poller;
        this.mensajeria = mensajeria;
        this.parametros = parametros;
        this.instancia = instancia;
    }

    @GetMapping("/estado")
    public Map<String, Object> estado() {
        Map<String, Object> m = new LinkedHashMap<>(poller.estado());
        m.put("instancia", instancia);
        m.put("adaptadorMensajeria", mensajeria.activo().nombre());
        m.put("relojFactor", parametros.relojFactor());
        m.put("calendarioReintentosMin", parametros.calendarioMinutos());
        return m;
    }
}
