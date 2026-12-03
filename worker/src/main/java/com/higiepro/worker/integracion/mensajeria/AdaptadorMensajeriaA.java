package com.higiepro.worker.integracion.mensajeria;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;
import java.util.LinkedHashMap;
import java.util.Map;

/** Proveedor A "MensajeRápido" (SIMULADO): API JSON POST /v1/mensajes, respuesta 202 {id}. */
@Component
public class AdaptadorMensajeriaA implements PuertoMensajeria {
    private final HttpClient http = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(1)).build();
    private final ObjectMapper om;
    private final String base;

    public AdaptadorMensajeriaA(ObjectMapper om, @Value("${higiepro.mensajeria-a-url}") String base) {
        this.om = om;
        this.base = base;
    }

    @Override public String nombre() { return "MENSAJERIA_A"; }
    @Override public String urlSalud() { return base + "/salud"; }

    @Override
    public ResultadoEnvio enviar(Mensaje m) throws Exception {
        Map<String, Object> cuerpo = new LinkedHashMap<>();
        cuerpo.put("to", m.destinatario());
        cuerpo.put("subject", m.asunto());
        cuerpo.put("body", m.cuerpo());
        cuerpo.put("channel", "email");
        cuerpo.put("reference", m.referencia());
        cuerpo.put("eventId", m.eventoId());
        HttpRequest req = HttpRequest.newBuilder(URI.create(base + "/v1/mensajes")).timeout(Duration.ofSeconds(3))
                .header("Content-Type", "application/json").header("Idempotency-Key", m.claveIdempotencia())
                .POST(HttpRequest.BodyPublishers.ofString(om.writeValueAsString(cuerpo))).build();
        HttpResponse<String> r = http.send(req, HttpResponse.BodyHandlers.ofString());
        if (r.statusCode() != 202 && r.statusCode() != 200) throw new IOException("MensajeRápido respondió HTTP " + r.statusCode());
        JsonNode n = om.readTree(r.body());
        return new ResultadoEnvio(n.path("id").asText(), r.statusCode());
    }
}
