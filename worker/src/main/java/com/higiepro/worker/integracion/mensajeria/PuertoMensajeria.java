package com.higiepro.worker.integracion.mensajeria;

/** Puerto de mensajería (ESCC-17). El despachador no conoce el formato de cada proveedor. */
public interface PuertoMensajeria {
    String nombre();

    /** Envía el mensaje; la clave de idempotencia permite al proveedor descartar reenvíos del mismo mensaje. */
    ResultadoEnvio enviar(Mensaje m) throws Exception;

    /** URL de salud del proveedor para el monitoreo. */
    String urlSalud();

    record Mensaje(String claveIdempotencia, String destinatario, String asunto, String cuerpo, String referencia, String eventoId) {}

    record ResultadoEnvio(String idMensajeProveedor, int estadoHttp) {}
}
