package com.higiepro.dashboard.controller;

import com.higiepro.dashboard.service.ServicioDashboard;
import com.higiepro.dashboard.service.ServicioDashboard.SolicitudIndicador;
import jakarta.validation.Valid;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.http.HttpStatus;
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

import java.time.LocalDate;
import java.util.List;
import java.util.Map;

/** Dashboard gerencial (P-08): solo ROLE_GERENCIA_GENERAL y ROLE_GERENCIA_COMERCIAL (6.3, ESC-ND-04). */
@RestController
@RequestMapping("/api/dashboard")
@PreAuthorize("hasAnyRole('GERENCIA_GENERAL','GERENCIA_COMERCIAL')")
public class DashboardController {
    private final ServicioDashboard servicio;

    public DashboardController(ServicioDashboard servicio) {
        this.servicio = servicio;
    }

    @GetMapping("/metricas")
    public Map<String, Object> metricas(@RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate desde,
                                        @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate hasta) {
        return servicio.metricas(desde, hasta);
    }

    @GetMapping("/fuentes")
    public List<Map<String, Object>> fuentes() {
        return servicio.fuentes();
    }

    @GetMapping("/indicadores")
    public List<Map<String, Object>> definiciones() {
        return servicio.definiciones();
    }

    @PostMapping("/indicadores")
    @ResponseStatus(HttpStatus.CREATED)
    public Map<String, Object> crear(@Valid @RequestBody SolicitudIndicador s) {
        return servicio.crearIndicador(s);
    }

    public record Activacion(boolean activo) {}

    @PatchMapping("/indicadores/{codigo}")
    public Map<String, Object> activar(@PathVariable String codigo, @RequestBody Activacion a) {
        return servicio.activar(codigo, a.activo());
    }

    @GetMapping("/indicadores/{codigo}/registros")
    public Map<String, Object> registros(@PathVariable String codigo,
                                         @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate desde,
                                         @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate hasta,
                                         @RequestParam(required = false) String grupo) {
        return servicio.registros(codigo, desde, hasta, grupo);
    }

    @GetMapping("/indicadores/{codigo}/conciliacion")
    public Map<String, Object> conciliacion(@PathVariable String codigo,
                                            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate desde,
                                            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate hasta) {
        return servicio.conciliacion(codigo, desde, hasta);
    }
}
