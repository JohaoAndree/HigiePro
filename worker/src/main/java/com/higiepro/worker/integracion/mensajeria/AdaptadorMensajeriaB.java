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

/**
 * Proveedor B "NotiExpress" (SIMULADO), protegido con Resilience4j 2.2 (timeout 2 s, bulkhead 10).
 * Mismo puerto PuertoMensajeria: sustituible por configuración (ESCC-17).
 */
@Component
public class AdaptadorMensajeriaB implements PuertoMensajeria {
    private final HttpClient http = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(1)).build();
    private final ObjectMapper om;
    private final String base;
    private final ResilienciaProveedor resiliencia;

    public AdaptadorMensajeriaB(ObjectMapper om,
                                @Value("${higiepro.mensajeria-b-url}") String base,
                                @Value("${higiepro.resilience.timeout-ms:2000}") long timeoutMs,
                                @Value("${higiepro.resilience.bulkhead-max:10}") int bulkheadMax) {
        this.om = om;
        this.base = base;
        this.resiliencia = new ResilienciaProveedor("mensajeria-b", timeoutMs, bulkheadMax);
    }

    @Override public String nombre() { return "MENSAJERIA_B"; }
    @Override public String urlSalud() { return base + "/salud"; }
    @Override public CircuitBreaker circuitBreaker() { return resiliencia.circuitBreaker(); }
    @Override public Bulkhead bulkhead() { return resiliencia.bulkhead(); }

    @Override
    public ResultadoEnvio enviar(Mensaje m) throws Exception {
        Map<String, Object> cuerpo = new LinkedHashMap<>();
        cuerpo.put("destino", m.destinatario());
        cuerpo.put("titulo", m.asunto());
        cuerpo.put("contenido", m.cuerpo());
        cuerpo.put("ref", m.referencia());
        cuerpo.put("evento", m.eventoId());
        String payload = om.writeValueAsString(cuerpo);
        return resiliencia.ejecutar(() -> {
            HttpRequest req = HttpRequest.newBuilder(URI.create(base + "/api/send")).timeout(resiliencia.timeout())
                    .header("Content-Type", "application/json").header("X-Api-Key", "demo-local-ficticia").header("X-Request-Id", m.claveIdempotencia())
                    .POST(HttpRequest.BodyPublishers.ofString(payload)).build();
            HttpResponse<String> r = http.send(req, HttpResponse.BodyHandlers.ofString());
            JsonNode n = r.body() == null || r.body().isBlank() ? om.createObjectNode() : om.readTree(r.body());
            if (r.statusCode() != 200 || !n.path("ok").asBoolean(false)) throw new IOException("NotiExpress rechazó el envío: HTTP " + r.statusCode());
            return new ResultadoEnvio(n.path("ticket").asText(), r.statusCode());
        });
    }
}
