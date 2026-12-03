package com.higiepro.pedidos.controller;

import com.higiepro.comun.Pagina;
import com.higiepro.pedidos.service.ServicioPedidos;
import com.higiepro.pedidos.service.ServicioPedidos.CambioEstadoPedido;
import com.higiepro.pedidos.service.ServicioPedidos.ModificacionPedido;
import com.higiepro.pedidos.service.ServicioPedidos.SolicitudPedido;
import com.higiepro.pedidos.service.SincronizadorStock;
import jakarta.validation.Valid;
import org.springframework.http.HttpStatus;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

import java.util.Arrays;
import java.util.List;
import java.util.Map;

/** API de Pedidos para el back-office (P-03). Roles según la matriz del proyecto (5.2, 5.6.5, 6.3). */
@RestController
@RequestMapping("/api/pedidos")
public class PedidosController {
    private static final String LECTURA = "hasAnyRole('COMERCIAL','SUPERVISOR_VENTAS','ALMACEN','FINANZAS','ATENCION','SUPERVISOR_POSTVENTA','GERENCIA_COMERCIAL','GERENCIA_GENERAL')";
    private static final String COMERCIAL = "hasAnyRole('COMERCIAL','SUPERVISOR_VENTAS')";

    private final ServicioPedidos servicio;
    private final SincronizadorStock sincronizador;

    public PedidosController(ServicioPedidos servicio, SincronizadorStock sincronizador) {
        this.servicio = servicio;
        this.sincronizador = sincronizador;
    }

    @GetMapping
    @PreAuthorize(LECTURA)
    public Pagina<Map<String, Object>> listar(@RequestParam(required = false) String q, @RequestParam(required = false) String estado,
                                              @RequestParam(required = false) String canal, @RequestParam(required = false) Long clienteId,
                                              @RequestParam(required = false) String sede, @RequestParam(required = false) Integer pagina,
                                              @RequestParam(required = false) Integer tamano) {
        return servicio.listar(q, estado, canal, clienteId, sede, pagina, tamano);
    }

    @PostMapping
    @ResponseStatus(HttpStatus.CREATED)
    @PreAuthorize(COMERCIAL)
    public Map<String, Object> crear(@Valid @RequestBody SolicitudPedido s) {
        return servicio.crear(s);
    }

    @GetMapping("/{id}")
    @PreAuthorize(LECTURA)
    public Map<String, Object> detalle(@PathVariable long id) {
        return servicio.detalle(id);
    }

    @PutMapping("/{id}")
    @PreAuthorize(COMERCIAL)
    public Map<String, Object> modificar(@PathVariable long id, @Valid @RequestBody ModificacionPedido m) {
        return servicio.modificar(id, m);
    }

    public record Confirmacion(Integer version) {}

    @PostMapping("/{id}/confirmar")
    @PreAuthorize(COMERCIAL)
    public Map<String, Object> confirmar(@PathVariable long id, @RequestBody(required = false) Confirmacion c) {
        return servicio.confirmar(id, c == null ? null : c.version());
    }

    @PostMapping("/{id}/estado")
    @PreAuthorize("hasAnyRole('COMERCIAL','SUPERVISOR_VENTAS','ALMACEN')")
    public Map<String, Object> cambiarEstado(@PathVariable long id, @Valid @RequestBody CambioEstadoPedido c) {
        return servicio.cambiarEstado(id, c);
    }

    @GetMapping("/disponibilidad")
    @PreAuthorize(LECTURA)
    public Map<String, Object> disponibilidad(@RequestParam String skus, @RequestParam(defaultValue = "LIMA") String sede) {
        return servicio.disponibilidad(Arrays.stream(skus.split(",")).map(String::trim).filter(s -> !s.isEmpty()).toList(), sede);
    }

    @GetMapping("/productos")
    @PreAuthorize(LECTURA)
    public List<Map<String, Object>> productos(@RequestParam(required = false) String q, @RequestParam(defaultValue = "LIMA") String sede) {
        return servicio.buscarProductos(q, sede);
    }

    @GetMapping("/stock")
    @PreAuthorize(LECTURA)
    public Pagina<Map<String, Object>> stock(@RequestParam(required = false) String q, @RequestParam(required = false) String sede,
                                             @RequestParam(required = false) Integer pagina, @RequestParam(required = false) Integer tamano) {
        return servicio.stock(q, sede, pagina, tamano);
    }

    public record SolicitudSincronizacion(List<String> skus, String sede) {}

    @PostMapping("/stock/sincronizar")
    @PreAuthorize("hasAnyRole('SUPERVISOR_VENTAS','ALMACEN','DEMO_TECNICO')")
    public Map<String, Object> sincronizar(@RequestBody(required = false) SolicitudSincronizacion s) {
        return sincronizador.sincronizar(s == null ? null : s.skus(), s == null ? null : s.sede());
    }

    @GetMapping("/stock/ultima-sincronizacion")
    @PreAuthorize(LECTURA)
    public Map<String, Object> ultimaSincronizacion() {
        return sincronizador.ultimo();
    }

    @GetMapping("/rechazos")
    @PreAuthorize("hasAnyRole('COMERCIAL','SUPERVISOR_VENTAS','GERENCIA_COMERCIAL','GERENCIA_GENERAL')")
    public List<Map<String, Object>> rechazos(@RequestParam(defaultValue = "30") int limite) {
        return servicio.rechazosRecientes(limite);
    }
}
