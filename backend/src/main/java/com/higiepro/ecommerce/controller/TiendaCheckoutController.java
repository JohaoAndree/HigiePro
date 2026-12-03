package com.higiepro.ecommerce.controller;

import com.higiepro.comun.ErrorNegocio;
import com.higiepro.ecommerce.service.ServicioCheckout;
import com.higiepro.ecommerce.service.ServicioCheckout.SolicitudCheckout;
import com.higiepro.integracion.api.PuertoPasarela;
import com.higiepro.pedidos.api.GestionPedidos;
import com.higiepro.seguridad.AccesoCliente;
import jakarta.validation.Valid;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/** Checkout web con cabecera Idempotency-Key (RF4.9) y consultas de pedidos del cliente autenticado. */
@RestController
@RequestMapping("/api/tienda")
public class TiendaCheckoutController {
    private final ServicioCheckout checkout;
    private final GestionPedidos pedidos;
    private final PuertoPasarela pasarela;
    private final AccesoCliente acceso;

    public TiendaCheckoutController(ServicioCheckout checkout, GestionPedidos pedidos, PuertoPasarela pasarela, AccesoCliente acceso) {
        this.checkout = checkout;
        this.pedidos = pedidos;
        this.pasarela = pasarela;
        this.acceso = acceso;
    }

    /** RF4.9: genera el pedido web. El cliente sale del token; precios y cantidades se recalculan en el servidor. */
    @PostMapping("/checkout")
    @PreAuthorize("hasRole('CLIENTE')")
    public Map<String, Object> checkout(@RequestHeader(value = "Idempotency-Key", required = false) String clave,
                                        @Valid @RequestBody SolicitudCheckout s) {
        return checkout.checkout(acceso.clienteDelToken(), clave, s);
    }

    @GetMapping("/mis-pedidos")
    @PreAuthorize("hasRole('CLIENTE')")
    public List<GestionPedidos.PedidoResumen> misPedidos() {
        return pedidos.pedidosDeCliente(acceso.clienteDelToken(), 30);
    }

    @GetMapping("/mis-pedidos/{id}")
    @PreAuthorize("hasRole('CLIENTE')")
    public Map<String, Object> miPedido(@PathVariable long id) {
        long propio = acceso.clienteDelToken();
        GestionPedidos.PedidoResumen p = pedidos.obtenerDetalle(id).orElseThrow(() -> ErrorNegocio.noEncontrado("PEDIDO_NO_EXISTE", "Pedido no encontrado"));
        if (p.clienteId() != propio) {
            throw new AccessDeniedException("El pedido " + id + " pertenece a otro cliente");
        }
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("pedido", p);
        m.put("pago", pasarela.transaccionDePedido(id).orElse(null));
        return m;
    }
}
