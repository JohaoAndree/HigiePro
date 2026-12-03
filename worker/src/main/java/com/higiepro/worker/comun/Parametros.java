package com.higiepro.worker.comun;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;

import java.time.Duration;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/** Parámetros operativos (integracion.parametro) y adaptador activo por servicio, releídos cada 2 s. */
@Component
public class Parametros {
    private final JdbcTemplate jdbc;
    private final double relojFactor;
    private volatile Map<String, String> valores = Map.of();
    private volatile Map<String, String> adaptadores = Map.of();
    private volatile long cargado = 0;

    public Parametros(JdbcTemplate jdbc, @Value("${higiepro.reloj.factor:1}") double relojFactor) {
        this.jdbc = jdbc;
        this.relojFactor = Math.max(1.0, relojFactor);
    }

    private synchronized void recargar() {
        if (System.currentTimeMillis() - cargado < 2000) return;
        Map<String, String> v = new HashMap<>();
        jdbc.query("SELECT clave, valor FROM integracion.parametro", rs -> {
            v.put(rs.getString(1), rs.getString(2));
        });
        Map<String, String> a = new HashMap<>();
        jdbc.query("SELECT servicio, adaptador_activo FROM integracion.config_proveedor", rs -> {
            a.put(rs.getString(1), rs.getString(2));
        });
        valores = v;
        adaptadores = a;
        cargado = System.currentTimeMillis();
    }

    public double relojFactor() {
        return relojFactor;
    }

    public int reservaWebMinutos() {
        recargar();
        try {
            return Integer.parseInt(valores.getOrDefault("RESERVA_WEB_MINUTOS", "30"));
        } catch (NumberFormatException e) {
            return 30;
        }
    }

    /** Calendario de reintentos (minutos) — 4.5 D2: 1, 2, 5, 10 y 30 min (valor propuesto por validar). */
    public List<Integer> calendarioMinutos() {
        recargar();
        List<Integer> r = new ArrayList<>();
        for (String s : valores.getOrDefault("REINTENTOS_MINUTOS", "1,2,5,10,30").split(",")) {
            try {
                r.add(Integer.parseInt(s.trim()));
            } catch (NumberFormatException ignored) {
                // valor inválido: se omite
            }
        }
        return r.isEmpty() ? List.of(1, 2, 5, 10, 30) : r;
    }

    /** Espera antes del siguiente intento tras {@code intentosRealizados} fallidos, aplicando el reloj de la demo. */
    public Duration esperaTras(int intentosRealizados) {
        List<Integer> cal = calendarioMinutos();
        int minutos = cal.get(Math.min(intentosRealizados, cal.size()) - 1);
        long segundos = Math.max(1, Math.round(minutos * 60 / relojFactor()));
        return Duration.ofSeconds(segundos);
    }

    public int maximoIntentos() {
        return calendarioMinutos().size() + 1; // intento inicial + 5 reintentos
    }

    public String adaptadorActivo(String servicio) {
        recargar();
        return adaptadores.get(servicio);
    }
}
