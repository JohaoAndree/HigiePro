package com.higiepro.pedidos.service;

import com.higiepro.pedidos.api.ConsultaDisponibilidad;
import org.springframework.jdbc.core.namedparam.MapSqlParameterSource;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.stereotype.Service;

import java.time.OffsetDateTime;
import java.util.Collection;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * Disponibilidad y reservas (4.2 D1 y D3). La regla de no sobreventa la garantiza el motor:
 * UPDATE condicional (fisico − reservado ≥ cantidad) + CHECK (reservado ≤ fisico).
 */
@Service
public class ReservaStockService implements ConsultaDisponibilidad {
    public enum Aplicacion { ACTUALIZADO, CREADO, CONFLICTO }

    public record Reserva(String sku, String sede, int cantidad, String estado, OffsetDateTime venceEn) {}

    private final NamedParameterJdbcTemplate jdbc;

    public ReservaStockService(NamedParameterJdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    @Override
    public Map<String, Disponibilidad> consultar(Collection<String> skus, String sede) {
        Map<String, Disponibilidad> r = new HashMap<>();
        if (skus == null || skus.isEmpty()) return r;
        jdbc.query("SELECT sku, sede, fisico, reservado, sincronizado_en, fuente FROM pedidos.stock_producto WHERE sede = :sede AND sku IN (:skus)",
                new MapSqlParameterSource("sede", sede).addValue("skus", skus), rs -> {
                    int fisico = rs.getInt("fisico");
                    int reservado = rs.getInt("reservado");
                    r.put(rs.getString("sku"), new Disponibilidad(rs.getString("sku"), rs.getString("sede"), fisico, reservado,
                            fisico - reservado, rs.getObject("sincronizado_en", OffsetDateTime.class), rs.getString("fuente")));
                });
        for (String s : skus) r.putIfAbsent(s, Disponibilidad.sinStock(s, sede));
        return r;
    }

    /** Reserva atómica: 0 filas actualizadas = disponibilidad insuficiente (la transacción se revierte). */
    public boolean reservar(String sku, String sede, int cantidad) {
        return jdbc.update("UPDATE pedidos.stock_producto SET reservado = reservado + :c WHERE sku = :s AND sede = :sede AND fisico - reservado >= :c",
                new MapSqlParameterSource("c", cantidad).addValue("s", sku).addValue("sede", sede)) == 1;
    }

    public void liberar(String sku, String sede, int cantidad) {
        jdbc.update("UPDATE pedidos.stock_producto SET reservado = reservado - :c WHERE sku = :s AND sede = :sede",
                new MapSqlParameterSource("c", cantidad).addValue("s", sku).addValue("sede", sede));
    }

    /** Despacho: las unidades salen del almacén (físico y reservado bajan juntos). */
    public void consumir(String sku, String sede, int cantidad) {
        jdbc.update("UPDATE pedidos.stock_producto SET reservado = reservado - :c, fisico = fisico - :c WHERE sku = :s AND sede = :sede",
                new MapSqlParameterSource("c", cantidad).addValue("s", sku).addValue("sede", sede));
    }

    /** Aplica el físico reportado por el inventario sin violar reservado ≤ físico; si lo violaría, marca conciliación. */
    public Aplicacion aplicarFisico(String sku, String sede, int fisico, String fuente) {
        MapSqlParameterSource p = new MapSqlParameterSource("s", sku).addValue("sede", sede).addValue("f", fisico).addValue("fuente", fuente);
        int n = jdbc.update("UPDATE pedidos.stock_producto SET fisico = :f, fisico_reportado = :f, sincronizado_en = clock_timestamp(), fuente = :fuente, requiere_conciliacion = false "
                + "WHERE sku = :s AND sede = :sede AND reservado <= :f", p);
        if (n == 1) return Aplicacion.ACTUALIZADO;
        int existe = jdbc.update("UPDATE pedidos.stock_producto SET fisico_reportado = :f, sincronizado_en = clock_timestamp(), fuente = :fuente, requiere_conciliacion = true "
                + "WHERE sku = :s AND sede = :sede", p);
        if (existe == 1) return Aplicacion.CONFLICTO;
        jdbc.update("INSERT INTO pedidos.stock_producto (sku, sede, fisico, reservado, fisico_reportado, sincronizado_en, fuente) VALUES (:s, :sede, :f, 0, :f, clock_timestamp(), :fuente) "
                + "ON CONFLICT (sku, sede) DO NOTHING", p);
        return Aplicacion.CREADO;
    }

    public void insertarReserva(long pedidoId, String sku, String sede, int cantidad, OffsetDateTime venceEn) {
        jdbc.update("INSERT INTO pedidos.reserva_stock (pedido_id, sku, sede, cantidad, estado, vence_en) VALUES (:p, :s, :sede, :c, 'ACTIVA', :v)",
                new MapSqlParameterSource("p", pedidoId).addValue("s", sku).addValue("sede", sede).addValue("c", cantidad).addValue("v", venceEn));
    }

    public void quitarVencimiento(long pedidoId) {
        jdbc.update("UPDATE pedidos.reserva_stock SET vence_en = NULL WHERE pedido_id = :p AND estado = 'ACTIVA'", Map.of("p", pedidoId));
    }

    /** Cierra las reservas activas de un pedido y devuelve qué se cerró (para liberar o consumir stock). */
    public List<Reserva> cerrarReservas(long pedidoId, String nuevoEstado, String motivo) {
        return jdbc.query("UPDATE pedidos.reserva_stock SET estado = :e, cerrada_en = clock_timestamp(), motivo_cierre = :m WHERE pedido_id = :p AND estado = 'ACTIVA' "
                        + "RETURNING sku, sede, cantidad, estado, vence_en",
                new MapSqlParameterSource("p", pedidoId).addValue("e", nuevoEstado).addValue("m", motivo),
                (rs, i) -> new Reserva(rs.getString(1), rs.getString(2), rs.getInt(3), rs.getString(4), rs.getObject(5, OffsetDateTime.class)));
    }

    public List<Map<String, Object>> reservasDe(long pedidoId) {
        return jdbc.queryForList("SELECT sku, sede, cantidad, estado, creada_en, vence_en, cerrada_en, motivo_cierre FROM pedidos.reserva_stock WHERE pedido_id = :p ORDER BY sku",
                Map.of("p", pedidoId));
    }

    public OffsetDateTime relojBaseDatos() {
        return jdbc.getJdbcTemplate().queryForObject("SELECT clock_timestamp()", OffsetDateTime.class);
    }
}
