package com.higiepro.integracion;

import com.higiepro.comun.ErrorNegocio;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;

import java.util.Arrays;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/** Adaptador activo por servicio externo, leído en ejecución (ESCC-17: cambio de proveedor por configuración). */
@Component
public class ConfigProveedores {
    private final JdbcTemplate jdbc;
    private volatile Map<String, String> activos = Map.of();
    private volatile long cargadoEn = 0;

    public ConfigProveedores(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    public String adaptadorActivo(String servicio) {
        long ahora = System.currentTimeMillis();
        if (ahora - cargadoEn > 2000) {
            Map<String, String> m = new HashMap<>();
            jdbc.query("SELECT servicio, adaptador_activo FROM integracion.config_proveedor", rs -> {
                m.put(rs.getString(1), rs.getString(2));
            });
            activos = m;
            cargadoEn = ahora;
        }
        return activos.get(servicio);
    }

    public List<Map<String, Object>> listar() {
        return jdbc.queryForList("SELECT servicio, adaptador_activo, adaptadores_disponibles, actualizado_por, actualizado_en FROM integracion.config_proveedor ORDER BY servicio");
    }

    public void cambiar(String servicio, String adaptador, String usuario) {
        List<Map<String, Object>> filas = jdbc.queryForList("SELECT adaptadores_disponibles FROM integracion.config_proveedor WHERE servicio = ?", servicio);
        if (filas.isEmpty()) throw ErrorNegocio.noEncontrado("SERVICIO_DESCONOCIDO", "Servicio externo no configurado: " + servicio);
        List<String> disponibles = Arrays.asList(String.valueOf(filas.get(0).get("adaptadores_disponibles")).split(","));
        if (!disponibles.contains(adaptador)) {
            throw ErrorNegocio.invalido("ADAPTADOR_DESCONOCIDO", "Adaptadores disponibles para " + servicio + ": " + disponibles);
        }
        jdbc.update("UPDATE integracion.config_proveedor SET adaptador_activo = ?, actualizado_por = ?, actualizado_en = now() WHERE servicio = ?",
                adaptador, usuario, servicio);
        cargadoEn = 0;
    }
}
