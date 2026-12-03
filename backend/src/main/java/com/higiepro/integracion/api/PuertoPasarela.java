package com.higiepro.integracion.api;

import java.math.BigDecimal;
import java.util.Optional;

/**
 * Puerto hacia la pasarela de pagos externa (RES-03). HigiePro solo guarda referencia y estado;
 * nunca recibe ni almacena datos de tarjeta. En la demo la pasarela es un SIMULADOR local ficticio.
 */
public interface PuertoPasarela {

    InicioPago iniciar(long pedidoId, String pedidoCodigo, long clienteId, BigDecimal monto);

    Optional<InicioPago> transaccionDePedido(long pedidoId);

    /** Verifica la firma HMAC y registra el callback. Es idempotente: un callback repetido se marca como duplicado. */
    ResultadoCallback registrarCallback(String cuerpoJson, String firma);

    record InicioPago(String referencia, String url, String estado, BigDecimal monto, long pedidoId, int callbacksRecibidos) {}

    record ResultadoCallback(String referencia, long pedidoId, String estadoTransaccion, boolean duplicado, int callbacksRecibidos) {}
}
