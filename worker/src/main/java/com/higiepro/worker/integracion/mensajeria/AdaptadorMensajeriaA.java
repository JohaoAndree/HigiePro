package com.higiepro.worker.integracion.mensajeria;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.higiepro.worker.integracion.ResilienciaProveedor;
import io.github.resilience4j.bulkhead.Bulkhead;
import io.github.resilience4j.circuitbreaker.CircuitBreaker;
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

/** Proveedor A "MensajeRápido" (SIMULADO), protegido con Resilience4j 2.2 (timeout 2 s, bulkhead 10). */
@Component
public class AdaptadorMensajeriaA implements PuertoMensajeria {
    private final HttpClient http = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(1)).build();
    private final ObjectMapper om;
    private final String base;
    private final ResilienciaProveedor resiliencia;

    public AdaptadorMensajeriaA(ObjectMapper om,
                                @Value("${higiepro.mensajeria-a-url}") String base,
                                @Value("${higiepro.resilience.timeout-ms:2000}") long timeoutMs,
                                @Value("${higiepro.resilience.bulkhead-max:10}") int bulkheadMax) {
        this.om = om;
        this.base = base;
        this.resiliencia = new ResilienciaProveedor("mensajeria-a", timeoutMs, bulkheadMax);
    }

    @Override public String nombre() { return "MENSAJERIA_A"; }
    @Override public String urlSalud() { return base + "/salud"; }
    @Override public CircuitBreaker circuitBreaker() { return resiliencia.circuitBreaker(); }
    @Override public Bulkhead bulkhead() { return resiliencia.bulkhead(); }

    @Override
    public ResultadoEnvio enviar(Mensaje m) throws Exception {
        Map<String, Object> cuerpo = new LinkedHashMap<>();
        cuerpo.put("to", m.destinatario());
        cuerpo.put("subject", m.asunto());
        cuerpo.put("body", m.cuerpo());
        cuerpo.put("channel", "email");
        cuerpo.put("reference", m.referencia());
        cuerpo.put("eventId", m.eventoId());
        String payload = om.writeValueAsString(cuerpo);
        return resiliencia.ejecutar(() -> {
            HttpRequest req = HttpRequest.newBuilder(URI.create(base + "/v1/mensajes")).timeout(resiliencia.timeout())
                    .header("Content-Type", "application/json").header("Idempotency-Key", m.claveIdempotencia())
                    .POST(HttpRequest.BodyPublishers.ofString(payload)).build();
            HttpResponse<String> r = http.send(req, HttpResponse.BodyHandlers.ofString());
            if (r.statusCode() != 202 && r.statusCode() != 200) throw new IOException("MensajeRápido respondió HTTP " + r.statusCode());
            JsonNode n = om.readTree(r.body());
            return new ResultadoEnvio(n.path("id").asText(), r.statusCode());
        });
    }
}
