package com.higiepro.pedidos.service;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.jdbc.core.namedparam.MapSqlParameterSource;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.stereotype.Component;

import java.util.List;
import java.util.Map;

/** Historial de estados de solo adición: actor, fecha/hora, estado anterior/nuevo, canal e instancia (ESCC-14). */
@Component
public class HistorialPedidos {
    private final NamedParameterJdbcTemplate jdbc;
    private final String instancia;

    public HistorialPedidos(NamedParameterJdbcTemplate jdbc, @Value("${higiepro.instancia}") String instancia) {
        this.jdbc = jdbc;
        this.instancia = instancia;
    }

    public void registrar(long pedidoId, String anterior, String nuevo, String usuario, String canal, String motivo) {
        jdbc.update("INSERT INTO pedidos.historial_estado_pedido (pedido_id, estado_anterior, estado_nuevo, usuario, canal, motivo, instancia) "
                        + "VALUES (:p, :a, :n, :u, :c, :m, :i)",
                new MapSqlParameterSource("p", pedidoId).addValue("a", anterior).addValue("n", nuevo).addValue("u", usuario)
                        .addValue("c", canal).addValue("m", motivo).addValue("i", instancia));
    }

    public List<Map<String, Object>> de(long pedidoId) {
        return jdbc.queryForList("SELECT id, estado_anterior, estado_nuevo, usuario, canal, motivo, instancia, fecha_hora FROM pedidos.historial_estado_pedido "
                + "WHERE pedido_id = :p ORDER BY fecha_hora, id", Map.of("p", pedidoId));
    }
}
