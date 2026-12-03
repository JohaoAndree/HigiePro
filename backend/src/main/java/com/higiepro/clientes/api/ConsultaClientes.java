package com.higiepro.clientes.api;

import java.math.BigDecimal;
import java.util.List;
import java.util.Optional;

/**
 * Interfaz pública de lectura del CRM (4.1 Decisión 2): la usan Pedidos, Atención, E-commerce y
 * Notificaciones para validar identidad, estado y condiciones del cliente sin acceder a su esquema.
 */
public interface ConsultaClientes {

    Optional<ClienteResumen> obtener(long clienteId);

    Optional<CondicionesComerciales> condiciones(long clienteId);

    List<ClienteResumen> clientesDeSegmento(long criterioId);

    Optional<String> nombreSegmento(long criterioId);

    record ClienteResumen(long id, String codigo, String tipoCliente, String tipoDocumento, String numeroDocumento,
                          String razonSocial, String correo, String telefono, String ciudad, String estado) {
        public boolean activo() { return "ACTIVO".equals(estado); }
    }

    record CondicionesComerciales(String listaPrecio, BigDecimal descuentoPct, BigDecimal lineaCredito, int diasCredito) {}
}
