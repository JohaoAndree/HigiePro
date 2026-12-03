package com.higiepro.worker.outbox;

import com.fasterxml.jackson.databind.JsonNode;

import java.time.OffsetDateTime;
import java.util.UUID;

/** Evento de dominio leído de una bandeja de salida (crm, pedidos o atencion). */
public record Evento(String esquema, UUID id, String tipo, int versionPayload, String agregadoId, JsonNode payload, OffsetDateTime creadoEn, int reprocesos) {

    public boolean esSemilla() {
        return "SEMILLA".equals(payload.path("origen").asText());
    }

    public String texto(String campo) {
        JsonNode n = payload.get(campo);
        return n == null || n.isNull() ? null : n.asText();
    }

    public Long numero(String campo) {
        JsonNode n = payload.get(campo);
        return n == null || n.isNull() ? null : n.asLong();
    }

    public OffsetDateTime fecha(String campo) {
        String s = texto(campo);
        return s == null ? null : OffsetDateTime.parse(s);
    }
}
