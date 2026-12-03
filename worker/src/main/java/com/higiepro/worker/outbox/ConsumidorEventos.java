package com.higiepro.worker.outbox;

/** Consumidor de eventos con deduplicación por (evento_id, consumidor) en SU propio esquema (4.6.2 §4). */
public interface ConsumidorEventos {
    String nombre();

    /** Esquema donde vive la tabla evento_procesado y los efectos del consumidor (una sola transacción por esquema). */
    String esquema();

    boolean interesa(String tipoEvento);

    void procesar(Evento evento);
}
