package com.higiepro.worker.outbox;

/** Consumidor de eventos con deduplicación centralizada por (evento_id, consumidor) en integracion.consumidor_evento_procesado (4.6.2 §4, V-08). */
public interface ConsumidorEventos {
    String nombre();

    /** Esquema donde viven los efectos del consumidor (una sola transacción). */
    String esquema();

    boolean interesa(String tipoEvento);

    void procesar(Evento evento);
}
