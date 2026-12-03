package com.higiepro.comun;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;

import java.util.HashMap;
import java.util.Map;

/**
 * Parámetros operativos enlazados en ejecución (integracion.parametro), con una copia en memoria de 3 s.
 * El factor de reloj se configura mediante la propiedad higiepro.reloj.factor (1 = tiempo real).
 */
@Component
public class Parametros {
    private final JdbcTemplate jdbc;
    private final double relojFactor;
    private volatile Map<String, String> cache = Map.of();
    private volatile long cargadoEn = 0;

    public Parametros(JdbcTemplate jdbc, @Value("${higiepro.reloj.factor:1}") double relojFactor) {
        this.jdbc = jdbc;
        this.relojFactor = relojFactor < 1 ? 1 : relojFactor;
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
        return relojFactor;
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
