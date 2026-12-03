package com.higiepro.worker.integracion.mensajeria;

import io.github.resilience4j.bulkhead.Bulkhead;
import io.github.resilience4j.circuitbreaker.CircuitBreaker;

/** Puerto de mensajería (ESCC-17). El despachador no conoce el formato de cada proveedor. */
public interface PuertoMensajeria {
    String nombre();

    /** Envía el mensaje; la clave de idempotencia permite al proveedor descartar reenvíos del mismo mensaje. */
    ResultadoEnvio enviar(Mensaje m) throws Exception;

    /** URL de salud del proveedor para el monitoreo (null cuando no aplica HTTP, p. ej. SMTP). */
    String urlSalud();

    CircuitBreaker circuitBreaker();

    Bulkhead bulkhead();

    record Mensaje(String claveIdempotencia, String destinatario, String asunto, String cuerpo, String referencia, String eventoId) {}

    record ResultadoEnvio(String idMensajeProveedor, int estadoHttp) {}
}
