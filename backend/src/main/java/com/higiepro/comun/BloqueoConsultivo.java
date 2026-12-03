package com.higiepro.comun;

import org.springframework.jdbc.core.ConnectionCallback;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;

import java.sql.ResultSet;
import java.sql.Statement;

/**
 * Ejecuta una tarea programada en UNA sola réplica a la vez usando un bloqueo consultivo de PostgreSQL.
 * El bloqueo se toma y se libera en la misma conexión (los bloqueos de sesión no sobreviven a otra conexión del pool).
 */
@Component
public class BloqueoConsultivo {
    private final JdbcTemplate jdbc;

    public BloqueoConsultivo(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    public boolean ejecutar(long clave, Runnable tarea) {
        Boolean ejecutada = jdbc.execute((ConnectionCallback<Boolean>) con -> {
            try (Statement st = con.createStatement(); ResultSet rs = st.executeQuery("SELECT pg_try_advisory_lock(" + clave + ")")) {
                if (!rs.next() || !rs.getBoolean(1)) return false;
            }
            try {
                tarea.run();
                return true;
            } finally {
                try (Statement st = con.createStatement()) {
                    st.execute("SELECT pg_advisory_unlock(" + clave + ")");
                }
            }
        });
        return Boolean.TRUE.equals(ejecutada);
    }
}
