package com.higiepro.atencion.controller;

import com.higiepro.atencion.service.GestionCasosService;
import com.higiepro.atencion.service.GestionCasosService.SolicitudLibroPublico;
import com.higiepro.comun.Pagina;
import com.higiepro.seguridad.AccesoCliente;
import com.higiepro.seguridad.UsuarioActual;
import jakarta.validation.Valid;
import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;
import org.springframework.http.HttpStatus;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

import java.math.BigDecimal;
import java.util.List;
import java.util.Map;

/**
 * Libro de Reclamaciones virtual de la tienda (RES-02, Ley N.° 29571). Registro público sin exigir sesión
 * previa (V-17); si hay usuario CLIENTE autenticado se asocia el clienteId del token.
 */
@RestController
@RequestMapping("/api/tienda/libro-reclamaciones")
public class LibroReclamacionesController {
    private final GestionCasosService servicio;
    private final AccesoCliente acceso;

    public LibroReclamacionesController(GestionCasosService servicio, AccesoCliente acceso) {
        this.servicio = servicio;
        this.acceso = acceso;
    }

    public record SolicitudLibro(@NotBlank @Pattern(regexp = "RECLAMO|QUEJA") String tipoRegistro,
                                 Long pedidoId,
                                 @NotBlank(message = "Seleccione el motivo") String motivoCodigo,
                                 @NotBlank(message = "Describa el detalle del reclamo") @Size(max = 2000) String detalle,
                                 @Size(max = 1000) String pedidoConsumidor,
                                 @DecimalMin("0.00") BigDecimal montoReclamado,
                                 @Size(max = 200) String nombreConsumidor,
                                 @Email(message = "Correo inválido") @Size(max = 150) String correoConsumidor) {}

    @GetMapping("/motivos")
    public List<Map<String, Object>> motivos() {
        return servicio.motivos("RECLAMO", false);
    }

    @PostMapping
    @ResponseStatus(HttpStatus.CREATED)
    public Map<String, Object> registrar(@Valid @RequestBody SolicitudLibro s) {
        Long clienteId = UsuarioActual.tiene("CLIENTE") ? acceso.clienteDelToken() : null;
        return servicio.registrarReclamoPublico(new SolicitudLibroPublico(
                clienteId, s.nombreConsumidor(), s.correoConsumidor(), s.tipoRegistro(),
                s.pedidoId(), s.motivoCodigo(), s.detalle(), s.pedidoConsumidor(), s.montoReclamado()));
    }

    @GetMapping("/mis-reclamos")
    @PreAuthorize("hasRole('CLIENTE')")
    public Pagina<Map<String, Object>> misReclamos() {
        return servicio.listar(null, null, null, null, acceso.clienteDelToken(), null, 0, 50);
    }
}
