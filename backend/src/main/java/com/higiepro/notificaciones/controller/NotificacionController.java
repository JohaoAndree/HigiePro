package com.higiepro.notificaciones.controller;

import com.higiepro.comun.Pagina;
import com.higiepro.notificaciones.service.ServicioNotificaciones;
import com.higiepro.notificaciones.service.ServicioNotificaciones.SolicitudCampana;
import com.higiepro.seguridad.AccesoCliente;
import com.higiepro.seguridad.UsuarioActual;
import jakarta.validation.Valid;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;
import java.util.Map;

/** Centro de notificaciones (P-07). El cliente web solo ve las suyas (ESC-ND-04, V-19). */
@RestController
public class NotificacionController {
    private static final String LECTURA = "hasAnyRole('COMERCIAL','SUPERVISOR_VENTAS','ATENCION','SUPERVISOR_POSTVENTA','GERENCIA_COMERCIAL','GERENCIA_GENERAL')";
    private final ServicioNotificaciones servicio;
    private final AccesoCliente acceso;

    public NotificacionController(ServicioNotificaciones servicio, AccesoCliente acceso) {
        this.servicio = servicio;
        this.acceso = acceso;
    }

    @GetMapping("/api/notificaciones")
    @PreAuthorize(LECTURA + " or hasRole('CLIENTE')")
    public Pagina<Map<String, Object>> listar(@RequestParam(required = false) Long clienteId, @RequestParam(required = false) String estado,
                                              @RequestParam(required = false) String tipo, @RequestParam(required = false) String referencia,
                                              @RequestParam(required = false) Integer pagina, @RequestParam(required = false) Integer tamano) {
        Long filtroCliente = clienteId;
        if (UsuarioActual.tiene("CLIENTE") && !UsuarioActual.tieneAlguno("COMERCIAL", "SUPERVISOR_VENTAS", "ATENCION", "SUPERVISOR_POSTVENTA", "GERENCIA_COMERCIAL", "GERENCIA_GENERAL")) {
            filtroCliente = acceso.clienteDelToken();
        }
        return servicio.listar(filtroCliente, estado, tipo, referencia, pagina, tamano);
    }

    @GetMapping("/api/notificaciones/resumen")
    @PreAuthorize(LECTURA)
    public Map<String, Object> resumen() {
        return servicio.resumen();
    }

    @GetMapping("/api/notificaciones/{id}")
    @PreAuthorize(LECTURA)
    public Map<String, Object> detalle(@PathVariable long id) {
        return servicio.detalle(id);
    }

    @PostMapping("/api/notificaciones/campanas")
    @PreAuthorize("hasAnyRole('GERENCIA_COMERCIAL','COMERCIAL','SUPERVISOR_VENTAS')")
    public Map<String, Object> crearCampana(@Valid @RequestBody SolicitudCampana s) {
        return servicio.crearCampana(s);
    }

    @GetMapping("/api/notificaciones/campanas")
    @PreAuthorize(LECTURA)
    public List<Map<String, Object>> campanas() {
        return servicio.campanas();
    }

    @GetMapping("/api/tienda/mis-notificaciones")
    @PreAuthorize("hasRole('CLIENTE')")
    public Pagina<Map<String, Object>> misNotificaciones() {
        return servicio.deCliente(acceso.clienteDelToken());
    }
}
