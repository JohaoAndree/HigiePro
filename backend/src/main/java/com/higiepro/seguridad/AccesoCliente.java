package com.higiepro.seguridad;

import org.springframework.security.access.AccessDeniedException;
import org.springframework.stereotype.Component;

import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Verificación estricta de propietario en el canal público (T-SEG-02, 5.4 T-ECO-07):
 * el preferred_username del token tiene la forma "cliente-{id}" y debe coincidir con el cliente
 * de la URL o del recurso. Precios y cantidades siempre se recalculan en el servidor.
 */
@Component
public class AccesoCliente {
    private static final Pattern PATRON = Pattern.compile("^cliente-(\\d+)$");

    public long clienteDelToken() {
        Matcher m = PATRON.matcher(UsuarioActual.nombre());
        if (!m.matches()) {
            throw new AccessDeniedException("El usuario autenticado no es un cliente de la tienda web");
        }
        return Long.parseLong(m.group(1));
    }

    public void verificarPropietario(long clienteId) {
        long propio = clienteDelToken();
        if (propio != clienteId) {
            throw new AccessDeniedException("Recurso del cliente " + clienteId + " solicitado por cliente-" + propio);
        }
    }
}
