package com.higiepro.seguridad;

import jakarta.servlet.http.HttpServletRequest;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;

/** Registra en seguridad.bitacora_acceso cada solicitud rechazada con 401/403 (ESCC-05). */
@Component
public class BitacoraAcceso {
    private static final Logger log = LoggerFactory.getLogger(BitacoraAcceso.class);
    private final JdbcTemplate jdbc;
    private final String instancia;

    public BitacoraAcceso(JdbcTemplate jdbc, @Value("${higiepro.instancia}") String instancia) {
        this.jdbc = jdbc;
        this.instancia = instancia;
    }

    public void registrar(HttpServletRequest req, int resultado, String motivo) {
        try {
            String ip = req.getHeader("X-Forwarded-For");
            if (ip == null || ip.isBlank()) ip = req.getRemoteAddr();
            String ruta = req.getRequestURI() + (req.getQueryString() != null ? "?" + req.getQueryString() : "");
            jdbc.update("INSERT INTO seguridad.bitacora_acceso (usuario, roles, metodo, ruta, resultado, motivo, ip, instancia) VALUES (?,?,?,?,?,?,?,?)",
                    UsuarioActual.nombre(), String.join(",", UsuarioActual.roles()), req.getMethod(),
                    recortar(ruta, 300), resultado, recortar(motivo, 300), recortar(ip, 60), instancia);
        } catch (RuntimeException e) {
            log.warn("No se pudo registrar el acceso rechazado: {}", e.getMessage());
        }
    }

    private static String recortar(String s, int max) {
        if (s == null) return null;
        return s.length() <= max ? s : s.substring(0, max);
    }
}
