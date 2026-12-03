package com.higiepro.integracion;

import com.higiepro.comun.ErrorNegocio;
import com.higiepro.comun.Instancia;
import com.higiepro.comun.Parametros;
import com.higiepro.integracion.api.PuertoInventario;
import com.higiepro.integracion.inventario.ServicioInventario;
import com.higiepro.seguridad.UsuarioActual;
import jakarta.validation.Valid;
import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

/**
 * Operación de la capa de Integración: estado de adaptadores, bitácora de llamadas, sustitución de proveedor,
 * parámetros enlazados en ejecución, alta de productos desde la herramienta comercial (simulada) y
 * re-procesamiento de eventos de la bandeja de salida. Las acciones técnicas exigen el rol DEMO_TECNICO
 * y solo existen si HIGIEPRO_DEMO_HABILITADA=true (entorno local).
 */
@RestController
@RequestMapping("/api/integracion")
public class IntegracionController {
    private static final Set<String> PARAMETROS_EDITABLES = Set.of("RESERVA_WEB_MINUTOS");
    private final JdbcTemplate jdbc;
    private final ConfigProveedores config;
    private final PuertoInventario inventario;
    private final ServicioInventario servicioInventario;
    private final Parametros parametros;
    private final Instancia instancia;

    public IntegracionController(JdbcTemplate jdbc, ConfigProveedores config, PuertoInventario inventario,
                                 ServicioInventario servicioInventario, Parametros parametros, Instancia instancia) {
        this.jdbc = jdbc;
        this.config = config;
        this.inventario = inventario;
        this.servicioInventario = servicioInventario;
        this.parametros = parametros;
        this.instancia = instancia;
    }

    private void exigirDemo() {
        if (!instancia.demoHabilitada()) throw ErrorNegocio.noEncontrado("NO_DISPONIBLE", "Función técnica deshabilitada en este entorno");
    }

    @GetMapping("/estado")
    @PreAuthorize("hasAnyRole('DEMO_TECNICO','SUPERVISOR_VENTAS','GERENCIA_GENERAL','GERENCIA_COMERCIAL')")
    public Map<String, Object> estado() {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("instancia", instancia.nombre());
        m.put("proveedores", config.listar());
        m.put("inventario", inventario.estado());
        m.put("parametros", jdbc.queryForList("SELECT clave, valor, descripcion, actualizado_por, actualizado_en FROM integracion.parametro ORDER BY clave"));
        m.put("relojFactor", parametros.relojFactor());
        return m;
    }

    @GetMapping("/log")
    @PreAuthorize("hasAnyRole('DEMO_TECNICO','SUPERVISOR_VENTAS','GERENCIA_GENERAL')")
    public List<Map<String, Object>> log(@RequestParam(defaultValue = "INVENTARIO") String servicio,
                                         @RequestParam(defaultValue = "50") int limite) {
        return jdbc.queryForList("SELECT id, servicio, operacion, adaptador, resultado, duracion_ms, detalle, instancia, fecha_hora FROM integracion.log_integracion WHERE servicio = ? ORDER BY id DESC LIMIT ?",
                servicio, Math.min(Math.max(limite, 1), 500));
    }

    public record SolicitudVerificacion(@NotEmpty List<String> skus, @NotBlank String sede) {}

    /** Llamada directa al adaptador activo para medir el contrato del legado (ESCC-11). */
    @PostMapping("/inventario/verificar")
    @PreAuthorize("hasRole('DEMO_TECNICO')")
    public Map<String, Object> verificar(@Valid @RequestBody SolicitudVerificacion s) {
        exigirDemo();
        Map<String, Object> m = new LinkedHashMap<>();
        try {
            PuertoInventario.ConsultaFisico c = inventario.consultarFisico(s.skus(), s.sede());
            m.put("resultado", "OK");
            m.put("fisico", c.fisicoPorSku());
            m.put("noEncontrados", c.noEncontrados());
            m.put("adaptador", c.adaptador());
            m.put("duracionMs", c.duracionMs());
        } catch (PuertoInventario.InventarioNoDisponibleException e) {
            m.put("resultado", e.resultado());
            m.put("mensaje", e.getMessage());
            m.put("adaptador", e.adaptador());
            m.put("duracionMs", e.duracionMs());
        }
        m.put("instancia", instancia.nombre());
        return m;
    }

    @PostMapping("/inventario/reiniciar-metricas")
    @PreAuthorize("hasRole('DEMO_TECNICO')")
    public PuertoInventario.EstadoAdaptador reiniciarMetricas() {
        exigirDemo();
        servicioInventario.reiniciarMetricas();
        return inventario.estado();
    }

    public record CambioAdaptador(@NotBlank String adaptador) {}

    @PutMapping("/proveedores/{servicio}")
    @PreAuthorize("hasRole('DEMO_TECNICO')")
    public List<Map<String, Object>> cambiarProveedor(@PathVariable String servicio, @Valid @RequestBody CambioAdaptador c) {
        exigirDemo();
        config.cambiar(servicio.toUpperCase(), c.adaptador().toUpperCase(), UsuarioActual.nombre());
        return config.listar();
    }

    public record CambioParametro(@NotBlank @Pattern(regexp = "^[0-9]{1,4}$", message = "Debe ser un entero entre 1 y 9999") String valor) {}

    @PutMapping("/parametros/{clave}")
    @PreAuthorize("hasRole('DEMO_TECNICO')")
    @Transactional
    public Map<String, Object> cambiarParametro(@PathVariable String clave, @Valid @RequestBody CambioParametro c) {
        exigirDemo();
        if (!PARAMETROS_EDITABLES.contains(clave)) throw ErrorNegocio.invalido("PARAMETRO_NO_EDITABLE", "Parámetros editables: " + PARAMETROS_EDITABLES);
        if (Integer.parseInt(c.valor()) < 1) throw ErrorNegocio.invalido("VALOR_INVALIDO", "Debe ser ≥ 1");
        jdbc.update("UPDATE integracion.parametro SET valor = ?, actualizado_por = ?, actualizado_en = now() WHERE clave = ?", c.valor(), UsuarioActual.nombre(), clave);
        parametros.invalidar();
        return Map.of("clave", clave, "valor", c.valor());
    }

    public record AltaProducto(@NotBlank @Pattern(regexp = "^[A-Z0-9-]{3,30}$") String sku, @NotBlank String nombre, String descripcion,
                               @NotBlank String categoria, @NotBlank String presentacion, @NotBlank String unidad, String icono,
                               @NotNull @DecimalMin("0.10") BigDecimal precio) {}

    /** Alta/actualización del maestro tal como la enviaría la herramienta comercial (simulada en la demo). */
    @PostMapping("/productos")
    @PreAuthorize("hasAnyRole('DEMO_TECNICO','GERENCIA_COMERCIAL')")
    @Transactional
    public Map<String, Object> altaProducto(@Valid @RequestBody AltaProducto p) {
        jdbc.update("""
                INSERT INTO integracion.producto (sku, nombre, descripcion, categoria, marca, presentacion, unidad, icono, precio_vigente, precio_actualizado_por, fuente)
                VALUES (?,?,?,?, 'Línea Institucional', ?,?,?,?,?, 'HERRAMIENTA_COMERCIAL')
                ON CONFLICT (sku) DO UPDATE SET nombre = EXCLUDED.nombre, descripcion = EXCLUDED.descripcion, categoria = EXCLUDED.categoria,
                  presentacion = EXCLUDED.presentacion, unidad = EXCLUDED.unidad, icono = EXCLUDED.icono,
                  precio_vigente = EXCLUDED.precio_vigente, precio_actualizado_en = now(), precio_actualizado_por = EXCLUDED.precio_actualizado_por, activo = true
                """, p.sku(), p.nombre(), p.descripcion(), p.categoria(), p.presentacion(), p.unidad(), p.icono() == null ? "🧴" : p.icono(), p.precio(), UsuarioActual.nombre());
        return Map.of("sku", p.sku(), "precio", p.precio(), "registradoPor", UsuarioActual.nombre());
    }

    public record CambioPrecio(@NotNull @DecimalMin("0.10") BigDecimal precio) {}

    /** Cambio de lista de precios en la herramienta comercial (simulado). La tienda lo revalida en el resumen (ESCC-07). */
    @PutMapping("/productos/{sku}/precio")
    @PreAuthorize("hasAnyRole('DEMO_TECNICO','GERENCIA_COMERCIAL')")
    @Transactional
    public Map<String, Object> cambiarPrecio(@PathVariable String sku, @Valid @RequestBody CambioPrecio c) {
        List<BigDecimal> previo = jdbc.queryForList("SELECT precio_vigente FROM integracion.producto WHERE sku = ? FOR UPDATE", BigDecimal.class, sku);
        if (previo.isEmpty()) throw ErrorNegocio.noEncontrado("PRODUCTO_NO_EXISTE", "No existe el producto " + sku);
        jdbc.update("UPDATE integracion.producto SET precio_vigente = ?, precio_actualizado_en = clock_timestamp(), precio_actualizado_por = ? WHERE sku = ?",
                c.precio(), UsuarioActual.nombre(), sku);
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("sku", sku);
        m.put("precioAnterior", previo.get(0));
        m.put("precioNuevo", c.precio());
        m.put("actualizadoPor", UsuarioActual.nombre());
        return m;
    }

    /** Eventos de las bandejas de salida de los tres módulos emisores (trazabilidad UI → persistencia). */
    @GetMapping("/eventos")
    @PreAuthorize("hasAnyRole('DEMO_TECNICO','GERENCIA_GENERAL')")
    public List<Map<String, Object>> eventos(@RequestParam(required = false) String agregadoId,
                                             @RequestParam(required = false) String tipo,
                                             @RequestParam(defaultValue = "50") int limite) {
        List<Map<String, Object>> r = new ArrayList<>();
        for (String esquema : List.of("pedidos", "atencion", "crm")) {
            StringBuilder sql = new StringBuilder("SELECT '" + esquema + "' AS modulo, id, tipo_evento, version_payload, agregado_tipo, agregado_id, estado, intentos, reprocesos, usuario, instancia, creado_en, publicado_en, payload::text AS payload FROM "
                    + esquema + ".outbox_evento WHERE 1=1");
            List<Object> args = new ArrayList<>();
            if (agregadoId != null && !agregadoId.isBlank()) { sql.append(" AND agregado_id = ?"); args.add(agregadoId); }
            if (tipo != null && !tipo.isBlank()) { sql.append(" AND tipo_evento = ?"); args.add(tipo); }
            sql.append(" ORDER BY creado_en DESC LIMIT ?");
            args.add(Math.min(Math.max(limite, 1), 500));
            r.addAll(jdbc.queryForList(sql.toString(), args.toArray()));
        }
        r.sort((a, b) -> String.valueOf(b.get("creado_en")).compareTo(String.valueOf(a.get("creado_en"))));
        return r.size() > limite ? r.subList(0, limite) : r;
    }

    /** Vuelve a dejar un evento como PENDIENTE: los consumidores deduplican por evento_id (ESCC-13). */
    @PostMapping("/eventos/{id}/reprocesar")
    @PreAuthorize("hasRole('DEMO_TECNICO')")
    public Map<String, Object> reprocesar(@PathVariable UUID id) {
        exigirDemo();
        for (String esquema : List.of("pedidos", "atencion", "crm")) {
            int n = jdbc.update("UPDATE " + esquema + ".outbox_evento SET estado = 'PENDIENTE', reprocesos = reprocesos + 1, publicado_en = NULL WHERE id = ?", id);
            if (n > 0) {
                return Map.of("eventoId", id, "modulo", esquema, "estado", "PENDIENTE", "solicitadoPor", UsuarioActual.nombre());
            }
        }
        throw ErrorNegocio.noEncontrado("EVENTO_NO_EXISTE", "No existe el evento " + id);
    }
}
