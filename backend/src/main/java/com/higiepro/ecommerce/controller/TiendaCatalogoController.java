package com.higiepro.ecommerce.controller;

import com.higiepro.clientes.api.ConsultaClientes;
import com.higiepro.comun.ErrorNegocio;
import com.higiepro.ecommerce.service.ServicioCatalogo;
import com.higiepro.seguridad.AccesoCliente;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.math.BigDecimal;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/** Catálogo público de la tienda (RF4.1–RF4.5, respaldado por caché Caffeine) y perfil del cliente web. */
@RestController
@RequestMapping("/api/tienda")
public class TiendaCatalogoController {
    private final ServicioCatalogo catalogo;
    private final ConsultaClientes clientes;
    private final AccesoCliente acceso;

    public TiendaCatalogoController(ServicioCatalogo catalogo, ConsultaClientes clientes, AccesoCliente acceso) {
        this.catalogo = catalogo;
        this.clientes = clientes;
        this.acceso = acceso;
    }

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

    static String sedeValida(String sede) {
        return "AREQUIPA".equalsIgnoreCase(sede) ? "AREQUIPA" : "LIMA";
    }
}
