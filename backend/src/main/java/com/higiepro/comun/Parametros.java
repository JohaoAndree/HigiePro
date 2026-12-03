package com.higiepro.comun;

import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;

import java.util.HashMap;
import java.util.Map;

/**
 * Parámetros operativos enlazados en ejecución (integracion.parametro), con una copia en memoria de 3 s.
 * RELOJ_FACTOR > 1 activa el reloj acelerado de la demo y se muestra en las interfaces y evidencias.
 */
@Component
public class Parametros {
    private final JdbcTemplate jdbc;
    private volatile Map<String, String> cache = Map.of();
    private volatile long cargadoEn = 0;

    public Parametros(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    private Map<String, String> valores() {
        long ahora = System.currentTimeMillis();
        if (ahora - cargadoEn > 3000) {
            Map<String, String> m = new HashMap<>();
            jdbc.query("SELECT clave, valor FROM integracion.parametro", rs -> {
                m.put(rs.getString(1), rs.getString(2));
            });
            cache = m;
            cargadoEn = ahora;
        }
        return cache;
    }

    public String texto(String clave, String porDefecto) {
        return valores().getOrDefault(clave, porDefecto);
    }

    public double relojFactor() {
        try {
            double f = Double.parseDouble(texto("RELOJ_FACTOR", "1"));
            return f < 1 ? 1 : f;
        } catch (NumberFormatException e) {
            return 1;
        }
    }

    public int reservaWebMinutos() {
        try {
            return Integer.parseInt(texto("RESERVA_WEB_MINUTOS", "30"));
        } catch (NumberFormatException e) {
            return 30;
        }
    }

    /** Vigencia efectiva de una reserva web en segundos, aplicando el reloj de la demo. */
    public long vigenciaReservaWebSegundos() {
        return Math.max(30, Math.round(reservaWebMinutos() * 60 / relojFactor()));
    }

    public void invalidar() {
        cargadoEn = 0;
    }
}
