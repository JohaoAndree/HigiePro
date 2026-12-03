package com.higiepro.clientes.controller;

import com.higiepro.clientes.service.GestionClientesService;
import com.higiepro.clientes.service.GestionClientesService.ActualizacionCliente;
import com.higiepro.clientes.service.GestionClientesService.CambioEstado;
import com.higiepro.clientes.service.GestionClientesService.ContactoInicial;
import com.higiepro.clientes.service.GestionClientesService.NuevaInteraccion;
import com.higiepro.clientes.service.GestionClientesService.SolicitudCliente;
import com.higiepro.comun.Pagina;
import jakarta.validation.Valid;
import org.springframework.http.HttpStatus;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;
import java.util.Map;

/** API del CRM (P-01). La autorización se verifica en el backend en cada operación (ESC-CRM-04). */
@RestController
@RequestMapping("/api/crm/clientes")
public class ClientesController {
    private static final String LECTURA = "hasAnyRole('COMERCIAL','SUPERVISOR_VENTAS','GERENCIA_COMERCIAL','GERENCIA_GENERAL','ATENCION','SUPERVISOR_POSTVENTA','FINANZAS')";
    private static final String ESCRITURA = "hasAnyRole('COMERCIAL','SUPERVISOR_VENTAS')";

    private final GestionClientesService servicio;

    public ClientesController(GestionClientesService servicio) {
        this.servicio = servicio;
    }

    @GetMapping
    @PreAuthorize(LECTURA)
    public Pagina<Map<String, Object>> buscar(@RequestParam(required = false) String q, @RequestParam(required = false) String tipo,
                                              @RequestParam(required = false) String estado, @RequestParam(required = false) String ciudad,
                                              @RequestParam(required = false) Long segmentoId,
                                              @RequestParam(required = false) Integer pagina, @RequestParam(required = false) Integer tamano) {
        return servicio.buscar(q, tipo, estado, ciudad, segmentoId, pagina, tamano);
    }

    @PostMapping
    @ResponseStatus(HttpStatus.CREATED)
    @PreAuthorize(ESCRITURA)
    public Map<String, Object> registrar(@Valid @RequestBody SolicitudCliente s) {
        return servicio.registrar(s);
    }

    @GetMapping("/{id}")
    @PreAuthorize(LECTURA)
    public Map<String, Object> ficha(@PathVariable long id) {
        return servicio.ficha(id);
    }

    @PutMapping("/{id}")
    @PreAuthorize(ESCRITURA)
    public Map<String, Object> actualizar(@PathVariable long id, @Valid @RequestBody ActualizacionCliente a) {
        return servicio.actualizar(id, a);
    }

    @PatchMapping("/{id}/estado")
    @PreAuthorize("hasAnyRole('COMERCIAL','SUPERVISOR_VENTAS','GERENCIA_COMERCIAL')")
    public Map<String, Object> cambiarEstado(@PathVariable long id, @Valid @RequestBody CambioEstado c) {
        return servicio.cambiarEstado(id, c);
    }

    @PostMapping("/{id}/contactos")
    @ResponseStatus(HttpStatus.CREATED)
    @PreAuthorize(ESCRITURA)
    public Map<String, Object> agregarContacto(@PathVariable long id, @Valid @RequestBody ContactoInicial c) {
        return servicio.agregarContacto(id, c);
    }

    @GetMapping("/{id}/interacciones")
    @PreAuthorize(LECTURA)
    public List<Map<String, Object>> interacciones(@PathVariable long id, @RequestParam(defaultValue = "50") int limite) {
        return servicio.interacciones(id, Math.min(Math.max(limite, 1), 200));
    }

    @PostMapping("/{id}/interacciones")
    @ResponseStatus(HttpStatus.CREATED)
    @PreAuthorize(ESCRITURA)
    public Map<String, Object> registrarInteraccion(@PathVariable long id, @Valid @RequestBody NuevaInteraccion n) {
        return servicio.registrarInteraccion(id, n);
    }

    /** Auditoría de modificaciones (ESC-CRM-08): quién, qué, cuándo y con qué versión. */
    @GetMapping("/{id}/historial")
    @PreAuthorize("hasAnyRole('COMERCIAL','SUPERVISOR_VENTAS','GERENCIA_COMERCIAL','GERENCIA_GENERAL')")
    public List<Map<String, Object>> historial(@PathVariable long id) {
        return servicio.historialCliente(id);
    }
}
