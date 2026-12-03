package com.higiepro.pedidos.service;

import com.fasterxml.jackson.databind.ObjectMapper;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import java.util.Map;

/** Deja constancia de cada operación rechazada (la transacción de negocio ya se revirtió por completo). */
@Component
public class RegistroRechazos {
    private static final Logger log = LoggerFactory.getLogger(RegistroRechazos.class);
    private final JdbcTemplate jdbc;
    private final ObjectMapper om;
    private final String instancia;

    public RegistroRechazos(JdbcTemplate jdbc, ObjectMapper om, @Value("${higiepro.instancia}") String instancia) {
        this.jdbc = jdbc;
        this.om = om;
        this.instancia = instancia;
    }

    @Transactional(propagation = Propagation.REQUIRES_NEW)
    public Long registrar(String operacion, String canal, Long clienteId, Long pedidoId, String usuario, String motivo, Map<String, Object> detalle) {
        try {
            return jdbc.queryForObject("INSERT INTO pedidos.intento_rechazado (operacion, canal, cliente_id, pedido_id, usuario, motivo, detalle, instancia) "
                            + "VALUES (?,?,?,?,?,?,?::jsonb,?) RETURNING id", Long.class,
                    operacion, canal, clienteId, pedidoId, usuario, motivo, om.writeValueAsString(detalle), instancia);
        } catch (Exception e) {
            log.warn("No se pudo registrar el rechazo {}: {}", motivo, e.getMessage());
            return null;
        }
    }
}
