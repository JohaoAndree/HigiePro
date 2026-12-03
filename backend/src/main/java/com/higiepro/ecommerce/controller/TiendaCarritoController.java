package com.higiepro.ecommerce.controller;

import com.higiepro.ecommerce.service.ServicioCarrito;
import com.higiepro.seguridad.AccesoCliente;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Min;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.Map;

/** Operaciones del carrito persistente de la tienda web (RF4.6–RF4.8, ESC-ECO-04). */
@RestController
@RequestMapping("/api/tienda")
public class TiendaCarritoController {
    private final ServicioCarrito carrito;
    private final AccesoCliente acceso;

    public TiendaCarritoController(ServicioCarrito carrito, AccesoCliente acceso) {
        this.carrito = carrito;
        this.acceso = acceso;
    }

    public record CantidadItem(@Min(value = 1, message = "La cantidad debe ser mayor a cero") int cantidad) {}

    @GetMapping("/clientes/{clienteId}/carrito")
    @PreAuthorize("hasRole('CLIENTE')")
    public Map<String, Object> verCarrito(@PathVariable long clienteId, @RequestParam(defaultValue = "LIMA") String sede) {
        acceso.verificarPropietario(clienteId);
        return carrito.ver(clienteId, TiendaCatalogoController.sedeValida(sede));
    }

    @PutMapping("/clientes/{clienteId}/carrito/items/{sku}")
    @PreAuthorize("hasRole('CLIENTE')")
    public Map<String, Object> fijarItem(@PathVariable long clienteId, @PathVariable String sku, @Valid @RequestBody CantidadItem c,
                                         @RequestParam(defaultValue = "LIMA") String sede) {
        acceso.verificarPropietario(clienteId);
        return carrito.fijarCantidad(clienteId, sku, c.cantidad(), TiendaCatalogoController.sedeValida(sede));
    }

    @DeleteMapping("/clientes/{clienteId}/carrito/items/{sku}")
    @PreAuthorize("hasRole('CLIENTE')")
    public Map<String, Object> quitarItem(@PathVariable long clienteId, @PathVariable String sku, @RequestParam(defaultValue = "LIMA") String sede) {
        acceso.verificarPropietario(clienteId);
        return carrito.quitar(clienteId, sku, TiendaCatalogoController.sedeValida(sede));
    }

    /** RF4.8: resumen revalidado en el servidor (precio vigente y disponibilidad, sin caché). */
    @GetMapping("/clientes/{clienteId}/carrito/resumen")
    @PreAuthorize("hasRole('CLIENTE')")
    public Map<String, Object> resumen(@PathVariable long clienteId, @RequestParam(defaultValue = "LIMA") String sede) {
        acceso.verificarPropietario(clienteId);
        return carrito.ver(clienteId, TiendaCatalogoController.sedeValida(sede));
    }
}
