package com.higiepro.clientes.controller;

import com.higiepro.clientes.service.SegmentacionService;
import com.higiepro.clientes.service.SegmentacionService.SolicitudCriterio;
import com.higiepro.seguridad.UsuarioActual;
import jakarta.validation.Valid;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;
import java.util.Map;

/** P-02: criterios de segmentación configurables (RF1.8). Solo usuarios autorizados los crean o modifican. */
@RestController
@RequestMapping("/api/crm/segmentos")
public class SegmentacionController {
    private final SegmentacionService servicio;

    public SegmentacionController(SegmentacionService servicio) {
        this.servicio = servicio;
    }

    @GetMapping
    @PreAuthorize("hasAnyRole('COMERCIAL','SUPERVISOR_VENTAS','GERENCIA_COMERCIAL','GERENCIA_GENERAL')")
    public List<Map<String, Object>> listar() {
        return servicio.listar();
    }

    @GetMapping("/{id}/clientes")
    @PreAuthorize("hasAnyRole('COMERCIAL','SUPERVISOR_VENTAS','GERENCIA_COMERCIAL','GERENCIA_GENERAL')")
    public List<Map<String, Object>> clientes(@PathVariable long id) {
        return servicio.clientes(id);
    }

    @PostMapping
    @PreAuthorize("hasAnyRole('GERENCIA_COMERCIAL','SUPERVISOR_VENTAS')")
    public Map<String, Object> guardar(@Valid @RequestBody SolicitudCriterio s) {
        return servicio.guardar(s);
    }

    @PostMapping("/recalcular")
    @PreAuthorize("hasAnyRole('GERENCIA_COMERCIAL','SUPERVISOR_VENTAS','COMERCIAL')")
    public Map<String, Object> recalcular() {
        return servicio.recalcularTodos(UsuarioActual.nombre());
    }
}
