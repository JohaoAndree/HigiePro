package com.higiepro.worker.comun;

import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;

/**
 * Actualiza dashboard.estado_fuente, base del aviso de "fuente no disponible" del tablero (ESC-ND-10, ESCC-12).
 * detectado_en conserva el instante en que la fuente dejó de estar OK.
 */
@Component
public class EstadoFuentes {
    private final JdbcTemplate jdbc;

    public EstadoFuentes(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    public void ok(String fuente, String detalle) {
        jdbc.update("UPDATE dashboard.estado_fuente SET estado = 'OK', detalle = ?, ultimo_ok_en = clock_timestamp(), detectado_en = NULL, actualizado_en = clock_timestamp() WHERE fuente = ?",
                recortar(detalle), fuente);
    }

    public void falla(String fuente, String estado, String detalle) {
        jdbc.update("UPDATE dashboard.estado_fuente SET estado = ?, detalle = ?, ultimo_fallo_en = clock_timestamp(), "
                        + "detectado_en = CASE WHEN estado = 'OK' OR detectado_en IS NULL THEN clock_timestamp() ELSE detectado_en END, actualizado_en = clock_timestamp() WHERE fuente = ?",
                estado, recortar(detalle), fuente);
    }

    private static String recortar(String s) {
        return s == null ? null : (s.length() > 300 ? s.substring(0, 300) : s);
    }
}
