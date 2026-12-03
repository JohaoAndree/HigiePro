package com.higiepro.pedidos.api;

import java.math.BigDecimal;
import java.time.OffsetDateTime;
import java.util.List;
import java.util.Map;
import java.util.Optional;

/** Interfaz pública de Pedidos para Atención (M3), E-commerce (M4) y Dashboard (M5). */
public interface GestionPedidos {

    Optional<PedidoResumen> obtenerDetalle(long pedidoId);

    /** Crea el pedido web con reserva atómica temporal y clave de operación idempotente (ESCC-09, ESCC-10). */
    ResultadoPedidoWeb crearPedidoWeb(SolicitudPedidoWeb solicitud);

    ResultadoTransicion confirmarPagoAprobado(long pedidoId, String referenciaPago);

    ResultadoTransicion cancelarPorPagoRechazado(long pedidoId, String referenciaPago);

    List<PedidoResumen> pedidosDeCliente(long clienteId, int limite);

    List<VentaConfirmada> ventasConfirmadas(OffsetDateTime desde, OffsetDateTime hasta);

    Map<String, Long> pedidosPorEstado(OffsetDateTime desde, OffsetDateTime hasta);

    record Linea(String sku, String descripcion, int cantidad, BigDecimal precioUnitario, BigDecimal subtotal) {}

    record PedidoResumen(long id, String codigo, long clienteId, String clienteNombre, String canal, String sede, String estado,
                         BigDecimal total, OffsetDateTime creadoEn, OffsetDateTime confirmadoEn, OffsetDateTime vencePagoEn,
                         boolean stockVerificado, List<Linea> lineas) {}

    record LineaSolicitada(String sku, int cantidad, BigDecimal precioAceptado) {}

    record SolicitudPedidoWeb(String claveOperacion, long clienteId, String clienteNombre, String clienteCorreo,
                              String tipoCliente, String sede, List<LineaSolicitada> lineas, String usuario) {}

    record ResultadoPedidoWeb(PedidoResumen pedido, boolean repetido, int usosClave, OffsetDateTime reservaEjecutadaEn,
                              Map<String, Object> verificacionInventario) {}

    record ResultadoTransicion(long pedidoId, String codigo, String estadoAnterior, String estadoNuevo, String resultado) {}

    record VentaConfirmada(long pedidoId, String codigo, String canal, String sede, BigDecimal total, OffsetDateTime confirmadoEn, String estado) {}
}
