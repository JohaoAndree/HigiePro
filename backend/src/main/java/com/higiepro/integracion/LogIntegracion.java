package com.higiepro.integracion;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;

/** Bitácora de llamadas a sistemas externos (integracion.log_integracion). */
@Component
public class LogIntegracion {
    private static final Logger log = LoggerFactory.getLogger(LogIntegracion.class);
    private final JdbcTemplate jdbc;
    private final String instancia;

    public LogIntegracion(JdbcTemplate jdbc, @Value("${higiepro.instancia}") String instancia) {
        this.jdbc = jdbc;
        this.instancia = instancia;
    }

    public void registrar(String servicio, String operacion, String adaptador, String resultado, long duracionMs, String detalle) {
        try {
            jdbc.update("INSERT INTO integracion.log_integracion (servicio, operacion, adaptador, resultado, duracion_ms, detalle, instancia) VALUES (?,?,?,?,?,?,?)",
                    servicio, operacion, adaptador, resultado, (int) duracionMs,
                    detalle == null ? null : (detalle.length() > 500 ? detalle.substring(0, 500) : detalle), instancia);
        } catch (RuntimeException e) {
            log.warn("No se pudo registrar la llamada de integración: {}", e.getMessage());
        }
    }
}
