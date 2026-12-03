package com.higiepro.ecommerce.controller;

import com.higiepro.clientes.api.ConsultaClientes;
import com.higiepro.comun.ErrorNegocio;
import com.higiepro.ecommerce.service.ServicioCarrito;
import com.higiepro.ecommerce.service.ServicioCatalogo;
import com.higiepro.ecommerce.service.ServicioCheckout;
import com.higiepro.ecommerce.service.ServicioCheckout.SolicitudCheckout;
import com.higiepro.integracion.api.PuertoPasarela;
import com.higiepro.pedidos.api.GestionPedidos;
import com.higiepro.seguridad.AccesoCliente;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Min;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.math.BigDecimal;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * API orientada a la tienda (Backend for Frontend, 4.4 D1): /api/tienda/**. Catálogo público; carrito, checkout y
 * pedidos solo para el cliente autenticado y dueño del recurso (verificación de propietario, ESC-ECO-04).
 */
@RestController
@RequestMapping("/api/tienda")
public class TiendaController {
    private final ServicioCatalogo catalogo;
    private final ServicioCarrito carrito;
    private final ServicioCheckout checkout;
    private final GestionPedidos pedidos;
    private final PuertoPasarela pasarela;
    private final ConsultaClientes clientes;
    private final AccesoCliente acceso;

    public TiendaController(ServicioCatalogo catalogo, ServicioCarrito carrito, ServicioCheckout checkout, GestionPedidos pedidos,
                            PuertoPasarela pasarela, ConsultaClientes clientes, AccesoCliente acceso) {
        this.catalogo = catalogo;
        this.carrito = carrito;
        this.checkout = checkout;
        this.pedidos = pedidos;
        this.pasarela = pasarela;
        this.clientes = clientes;
        this.acceso = acceso;
    }

    // ------------------------------------------------------------------ público (RF4.1–RF4.5)
    @GetMapping("/catalogo")
    public Map<String, Object> catalogo(@RequestParam(required = false) String q, @RequestParam(required = false) String categoria,
                                        @RequestParam(required = false) BigDecimal precioMin, @RequestParam(required = false) BigDecimal precioMax,
                                        @RequestParam(defaultValue = "false") boolean soloStock, @RequestParam(defaultValue = "LIMA") String sede,
                                        @RequestParam(defaultValue = "0") int pagina, @RequestParam(defaultValue = "12") int tamano) {
        return catalogo.catalogo(q, categoria, precioMin, precioMax, soloStock, sedeValida(sede), Math.max(pagina, 0), Math.min(Math.max(tamano, 1), 48));
    }

    @GetMapping("/categorias")
    public List<Map<String, Object>> categorias() {
        return catalogo.categorias();
    }

    @GetMapping("/productos/{sku}")
    public Map<String, Object> producto(@PathVariable String sku, @RequestParam(defaultValue = "LIMA") String sede) {
        return catalogo.detalle(sku, sedeValida(sede));
    }

    // ------------------------------------------------------------------ cliente autenticado
    @GetMapping("/mi-perfil")
    @PreAuthorize("hasRole('CLIENTE')")
    public Map<String, Object> perfil() {
        long id = acceso.clienteDelToken();
        ConsultaClientes.ClienteResumen c = clientes.obtener(id).orElseThrow(() -> ErrorNegocio.noEncontrado("CLIENTE_NO_EXISTE", "Cliente no registrado en el CRM"));
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("clienteId", c.id());
        m.put("codigo", c.codigo());
        m.put("nombre", c.razonSocial());
        m.put("correo", c.correo());
        m.put("ciudad", c.ciudad());
        m.put("estado", c.estado());
        return m;
    }

    @GetMapping("/clientes/{clienteId}/carrito")
    @PreAuthorize("hasRole('CLIENTE')")
    public Map<String, Object> verCarrito(@PathVariable long clienteId, @RequestParam(defaultValue = "LIMA") String sede) {
        acceso.verificarPropietario(clienteId);
        return carrito.ver(clienteId, sedeValida(sede));
    }

    public record CantidadItem(@Min(value = 1, message = "La cantidad debe ser mayor a cero") int cantidad) {}

    @PutMapping("/clientes/{clienteId}/carrito/items/{sku}")
    @PreAuthorize("hasRole('CLIENTE')")
    public Map<String, Object> fijarItem(@PathVariable long clienteId, @PathVariable String sku, @Valid @RequestBody CantidadItem c,
                                         @RequestParam(defaultValue = "LIMA") String sede) {
        acceso.verificarPropietario(clienteId);
        return carrito.fijarCantidad(clienteId, sku, c.cantidad(), sedeValida(sede));
    }

    @DeleteMapping("/clientes/{clienteId}/carrito/items/{sku}")
    @PreAuthorize("hasRole('CLIENTE')")
    public Map<String, Object> quitarItem(@PathVariable long clienteId, @PathVariable String sku, @RequestParam(defaultValue = "LIMA") String sede) {
        acceso.verificarPropietario(clienteId);
        return carrito.quitar(clienteId, sku, sedeValida(sede));
    }

    /** RF4.8: resumen revalidado en el servidor (precio vigente y disponibilidad, sin caché). */
    @GetMapping("/clientes/{clienteId}/carrito/resumen")
    @PreAuthorize("hasRole('CLIENTE')")
    public Map<String, Object> resumen(@PathVariable long clienteId, @RequestParam(defaultValue = "LIMA") String sede) {
        acceso.verificarPropietario(clienteId);
        return carrito.ver(clienteId, sedeValida(sede));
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

    private static String sedeValida(String sede) {
        return "AREQUIPA".equalsIgnoreCase(sede) ? "AREQUIPA" : "LIMA";
    }
}
