package com.higiepro.atencion.controller;

import com.higiepro.atencion.service.GestionCasosService;
import com.higiepro.atencion.service.GestionCasosService.Asignacion;
import com.higiepro.atencion.service.GestionCasosService.CambioEstadoCaso;
import com.higiepro.atencion.service.GestionCasosService.Cierre;
import com.higiepro.atencion.service.GestionCasosService.NuevoMotivo;
import com.higiepro.atencion.service.GestionCasosService.Respuesta;
import com.higiepro.atencion.service.GestionCasosService.SolicitudCaso;
import com.higiepro.comun.Pagina;
import com.higiepro.seguridad.UsuarioActual;
import jakarta.validation.Valid;
import org.springframework.http.HttpStatus;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;
import java.util.Map;

/** API de Atención al Cliente (P-04). Roles: ROLE_ATENCION, ROLE_SUPERVISOR_POSTVENTA y ROLE_COMERCIAL (5.3 T-ATC-04). */
@RestController
@RequestMapping("/api/atencion")
public class AtencionController {
    private static final String LECTURA = "hasAnyRole('ATENCION','SUPERVISOR_POSTVENTA','COMERCIAL','SUPERVISOR_VENTAS','GERENCIA_COMERCIAL','GERENCIA_GENERAL')";
    private static final String GESTION = "hasAnyRole('ATENCION','SUPERVISOR_POSTVENTA')";

    private final GestionCasosService servicio;

    public AtencionController(GestionCasosService servicio) {
        this.servicio = servicio;
    }

    @GetMapping("/casos")
    @PreAuthorize(LECTURA)
    public Pagina<Map<String, Object>> listar(@RequestParam(required = false) String q, @RequestParam(required = false) String tipo,
                                              @RequestParam(required = false) String estado, @RequestParam(required = false) String prioridad,
                                              @RequestParam(required = false) Long clienteId, @RequestParam(required = false) Long pedidoId,
                                              @RequestParam(required = false) Integer pagina, @RequestParam(required = false) Integer tamano) {
        return servicio.listar(q, tipo, estado, prioridad, clienteId, pedidoId, pagina, tamano);
    }

    @PostMapping("/casos")
    @ResponseStatus(HttpStatus.CREATED)
    @PreAuthorize("hasAnyRole('ATENCION','SUPERVISOR_POSTVENTA','COMERCIAL')")
    public Map<String, Object> registrar(@Valid @RequestBody SolicitudCaso s) {
        // RF3.1 y RF3.3 admiten al ejecutivo comercial; reclamos y devoluciones son de Atención (RF3.2, RF3.4).
        if (!UsuarioActual.tieneAlguno("ATENCION", "SUPERVISOR_POSTVENTA") && !List.of("CONSULTA", "INCIDENCIA").contains(s.tipoCaso())) {
            throw new AccessDeniedException("El rol comercial solo registra consultas e incidencias");
        }
        return servicio.registrar(s, "BACKOFFICE");
    }

    @GetMapping("/casos/{id}")
    @PreAuthorize(LECTURA)
    public Map<String, Object> detalle(@PathVariable long id) {
        return servicio.detalle(id);
    }

    @PostMapping("/casos/{id}/asignar")
    @PreAuthorize(GESTION)
    public Map<String, Object> asignar(@PathVariable long id, @Valid @RequestBody Asignacion a) {
        return servicio.asignar(id, a);
    }

    @PostMapping("/casos/{id}/respuestas")
    @PreAuthorize(GESTION)
    public Map<String, Object> responder(@PathVariable long id, @Valid @RequestBody Respuesta r) {
        return servicio.responder(id, r);
    }

    @PostMapping("/casos/{id}/estado")
    @PreAuthorize(GESTION)
    public Map<String, Object> cambiarEstado(@PathVariable long id, @Valid @RequestBody CambioEstadoCaso c) {
        return servicio.cambiarEstado(id, c);
    }

    /** Cierre formal: exige ROLE_SUPERVISOR_POSTVENTA (6.4 §3.1) y una respuesta registrada (ESC-ATC-06). */
    @PostMapping("/casos/{id}/cerrar")
    @PreAuthorize("hasRole('SUPERVISOR_POSTVENTA')")
    public Map<String, Object> cerrar(@PathVariable long id, @Valid @RequestBody Cierre c) {
        return servicio.cerrar(id, c);
    }

    @GetMapping("/catalogos/tipos")
    @PreAuthorize(LECTURA)
    public List<Map<String, Object>> tipos() {
        return servicio.tipos();
    }

    @GetMapping("/catalogos/motivos")
    @PreAuthorize(LECTURA)
    public List<Map<String, Object>> motivos(@RequestParam(required = false) String tipo, @RequestParam(defaultValue = "false") boolean inactivos) {
        return servicio.motivos(tipo, inactivos);
    }

    /** ESC-ATC-10: nuevo motivo por configuración, disponible de inmediato sin desplegar. */
    @PostMapping("/catalogos/motivos")
    @ResponseStatus(HttpStatus.CREATED)
    @PreAuthorize("hasAnyRole('SUPERVISOR_POSTVENTA','GERENCIA_COMERCIAL')")
    public Map<String, Object> agregarMotivo(@Valid @RequestBody NuevoMotivo n) {
        return servicio.agregarMotivo(n);
    }

    public record EstadoMotivo(boolean activo) {}

    @PatchMapping("/catalogos/motivos/{id}")
    @PreAuthorize("hasAnyRole('SUPERVISOR_POSTVENTA','GERENCIA_COMERCIAL')")
    public Map<String, Object> activarMotivo(@PathVariable long id, @RequestBody EstadoMotivo e) {
        return servicio.activarMotivo(id, e.activo());
    }
}
