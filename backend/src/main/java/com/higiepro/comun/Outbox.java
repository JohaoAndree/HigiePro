package com.higiepro.comun;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import java.util.Map;
import java.util.UUID;

/**
 * Bandeja de salida transaccional (4.6.2). El evento se inserta en el esquema del módulo emisor,
 * dentro de la MISMA transacción que confirma la operación de negocio (Propagation.MANDATORY).
 */
@Component
public class Outbox {
    public enum Esquema { crm, pedidos, atencion }

    private final JdbcTemplate jdbc;
    private final ObjectMapper om;
    private final Instancia instancia;

    public Outbox(JdbcTemplate jdbc, ObjectMapper om, Instancia instancia) {
        this.jdbc = jdbc;
        this.om = om;
        this.instancia = instancia;
    }

    @Transactional(propagation = Propagation.MANDATORY)
    public UUID publicar(Esquema esquema, String tipo, String agregadoTipo, Object agregadoId,
                         Map<String, Object> payload, String usuario) {
        UUID id = UUID.randomUUID();
        String json;
        try {
            json = om.writeValueAsString(payload);
        } catch (JsonProcessingException e) {
            throw new IllegalStateException("No se pudo serializar el evento " + tipo, e);
        }
        jdbc.update("INSERT INTO " + esquema.name() + ".outbox_evento (id, tipo_evento, version_payload, agregado_tipo, agregado_id, payload, estado, usuario, instancia) "
                        + "VALUES (?, ?, 1, ?, ?, ?::jsonb, 'PENDIENTE', ?, ?)",
                id, tipo, agregadoTipo, String.valueOf(agregadoId), json, usuario, instancia.nombre());
        return id;
    }
}
