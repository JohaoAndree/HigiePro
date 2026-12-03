package com.higiepro.ecommerce.service;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.higiepro.clientes.api.ConsultaClientes;
import com.higiepro.clientes.api.ConsultaClientes.ClienteResumen;
import com.higiepro.comun.ErrorNegocio;
import com.higiepro.comun.Instancia;
import com.higiepro.integracion.api.CatalogoMaestro;
import com.higiepro.integracion.api.CatalogoMaestro.ProductoMaestro;
import com.higiepro.integracion.api.PuertoPasarela;
import com.higiepro.integracion.api.PuertoPasarela.InicioPago;
import com.higiepro.pedidos.api.ConsultaDisponibilidad;
import com.higiepro.pedidos.api.ConsultaDisponibilidad.Disponibilidad;
import com.higiepro.pedidos.api.GestionPedidos;
import com.higiepro.pedidos.api.GestionPedidos.LineaSolicitada;
import com.higiepro.pedidos.api.GestionPedidos.ResultadoPedidoWeb;
import com.higiepro.pedidos.api.GestionPedidos.SolicitudPedidoWeb;
import com.higiepro.seguridad.UsuarioActual;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.jdbc.core.namedparam.MapSqlParameterSource;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.stereotype.Service;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Checkout web (P-06): revalidación síncrona obligatoria de precio y disponibilidad (ESCC-07), creación del pedido
 * en M2 con reserva atómica y clave de operación (ESCC-09, ESCC-10) y pago delegado a la pasarela (RES-03).
 */
@Service
public class ServicioCheckout {
    private static final Logger log = LoggerFactory.getLogger(ServicioCheckout.class);

    public record ItemCheckout(@NotBlank String sku, @Min(1) int cantidad, @NotNull BigDecimal precioAceptado) {}

    public record SolicitudCheckout(@NotEmpty(message = "El carrito está vacío") @Valid List<ItemCheckout> items,
                                    @Pattern(regexp = "LIMA|AREQUIPA") String sede) {}

    private final GestionPedidos pedidos;
    private final PuertoPasarela pasarela;
    private final ConsultaClientes clientes;
    private final ServicioCarrito carrito;
    private final ConsultaDisponibilidad disponibilidad;
    private final CatalogoMaestro maestro;
    private final NamedParameterJdbcTemplate jdbc;
    private final ObjectMapper om;
    private final Instancia instancia;

    public ServicioCheckout(GestionPedidos pedidos, PuertoPasarela pasarela, ConsultaClientes clientes, ServicioCarrito carrito,
                            ConsultaDisponibilidad disponibilidad, CatalogoMaestro maestro, NamedParameterJdbcTemplate jdbc,
                            ObjectMapper om, Instancia instancia) {
        this.pedidos = pedidos;
        this.pasarela = pasarela;
        this.clientes = clientes;
        this.carrito = carrito;
        this.disponibilidad = disponibilidad;
        this.maestro = maestro;
        this.jdbc = jdbc;
        this.om = om;
        this.instancia = instancia;
    }

    public Map<String, Object> checkout(long clienteId, String clave, SolicitudCheckout s) {
        if (clave == null || clave.isBlank()) throw ErrorNegocio.invalido("CLAVE_OPERACION_REQUERIDA", "Falta la cabecera Idempotency-Key");
        ClienteResumen c = clientes.obtener(clienteId).orElseThrow(() -> ErrorNegocio.conflicto("CLIENTE_NO_EXISTE", "Cliente no registrado"));
        if (!c.activo()) throw ErrorNegocio.conflicto("CLIENTE_INACTIVO", "La cuenta del cliente está inactiva");
        String sede = s.sede() == null ? c.ciudad() : s.sede();
        List<String> skus = s.items().stream().map(ItemCheckout::sku).toList();

        // 1) Revalidación síncrona antes de conectar con la pasarela (100 % de los checkouts).
        Map<String, ProductoMaestro> maestros = maestro.productos(skus);
        Map<String, Disponibilidad> disp = disponibilidad.consultar(skus, sede);
        List<Map<String, Object>> cambiosPrecio = new ArrayList<>();
        List<Map<String, Object>> sinStock = new ArrayList<>();
        for (ItemCheckout it : s.items()) {
            ProductoMaestro pm = maestros.get(it.sku());
            if (pm == null || !pm.activo()) throw ErrorNegocio.invalido("PRODUCTO_NO_HABILITADO", "Producto no disponible: " + it.sku());
            if (pm.precioVigente().compareTo(it.precioAceptado()) != 0) {
                Map<String, Object> m = new LinkedHashMap<>();
                m.put("sku", it.sku());
                m.put("nombre", pm.nombre());
                m.put("precioAceptado", it.precioAceptado());
                m.put("precioVigente", pm.precioVigente());
                cambiosPrecio.add(m);
            }
            Disponibilidad d = disp.get(it.sku());
            if (it.cantidad() > d.disponible()) {
                Map<String, Object> m = new LinkedHashMap<>();
                m.put("sku", it.sku());
                m.put("nombre", pm.nombre());
                m.put("solicitado", it.cantidad());
                m.put("disponible", Math.max(0, d.disponible()));
                sinStock.add(m);
            }
        }
        if (!cambiosPrecio.isEmpty()) {
            registrar(clienteId, clave, "PRECIO_CAMBIO", Map.of("cambios", cambiosPrecio), null);
            throw ErrorNegocio.conflicto("PRECIO_CAMBIO", "El precio de " + cambiosPrecio.size() + " producto(s) cambió. Revise el resumen actualizado antes de pagar. "
                    + "No se generó pedido ni cobro.", Map.of("cambios", cambiosPrecio));
        }
        if (!sinStock.isEmpty()) {
            registrar(clienteId, clave, "STOCK_INSUFICIENTE_PREVIO", Map.of("faltantes", sinStock), null);
            throw ErrorNegocio.conflicto("STOCK_INSUFICIENTE", "Ya no hay disponibilidad suficiente para " + sinStock.size() + " producto(s). No se generó pedido ni cobro.",
                    Map.of("faltantes", sinStock));
        }

        // 2) Pedido en M2 (mismas reglas que el canal B2B): reserva atómica + clave de operación.
        List<LineaSolicitada> lineas = s.items().stream().map(it -> new LineaSolicitada(it.sku(), it.cantidad(), it.precioAceptado())).toList();
        ResultadoPedidoWeb r;
        try {
            r = pedidos.crearPedidoWeb(new SolicitudPedidoWeb(clave, clienteId, c.razonSocial(), c.correo(), c.tipoCliente(), sede, lineas, UsuarioActual.nombre()));
        } catch (ErrorNegocio e) {
            registrar(clienteId, clave, e.getCodigo(), e.getDetalle(), null);
            throw e;
        }

        // 3) Pago delegado: una sola transacción de pago por pedido, aunque la compra se reenvíe.
        InicioPago pago = pasarela.transaccionDePedido(r.pedido().id())
                .orElseGet(() -> pasarela.iniciar(r.pedido().id(), r.pedido().codigo(), clienteId, r.pedido().total()));
        if (!r.repetido()) carrito.vaciar(clienteId);
        registrar(clienteId, clave, r.repetido() ? "REPETIDO_MISMO_PEDIDO" : "OK", Map.of("pedido", r.pedido().codigo(), "usosClave", r.usosClave()), r.pedido().id());

        Map<String, Object> res = new LinkedHashMap<>();
        res.put("resultado", r.repetido() ? "PEDIDO_EXISTENTE" : "PEDIDO_CREADO");
        res.put("repetido", r.repetido());
        res.put("usosClave", r.usosClave());
        res.put("claveOperacion", clave);
        res.put("pedido", r.pedido());
        Map<String, Object> pagoMap = new LinkedHashMap<>();
        pagoMap.put("referencia", pago.referencia());
        pagoMap.put("url", pago.url());
        pagoMap.put("estado", pago.estado());
        pagoMap.put("monto", pago.monto());
        res.put("pago", pagoMap);
        res.put("reservaEjecutadaEn", r.reservaEjecutadaEn());
        res.put("verificacionInventario", r.verificacionInventario());
        res.put("instancia", instancia.nombre());
        return res;
    }

    private void registrar(long clienteId, String clave, String resultado, Map<String, Object> detalle, Long pedidoId) {
        try {
            jdbc.update("INSERT INTO ecommerce.revalidacion_checkout (cliente_id, clave_operacion, resultado, detalle, pedido_id, instancia) VALUES (:c, :k, :r, CAST(:d AS jsonb), :p, :i)",
                    new MapSqlParameterSource("c", clienteId).addValue("k", clave).addValue("r", resultado)
                            .addValue("d", om.writeValueAsString(detalle == null ? Map.of() : detalle)).addValue("p", pedidoId).addValue("i", instancia.nombre()));
        } catch (Exception e) {
            log.warn("No se pudo registrar la revalidación de checkout: {}", e.getMessage());
        }
    }
}
