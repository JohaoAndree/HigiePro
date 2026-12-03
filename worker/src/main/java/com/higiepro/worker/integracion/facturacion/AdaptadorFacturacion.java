package com.higiepro.worker.integracion.facturacion;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.higiepro.worker.integracion.ResilienciaProveedor;
import io.github.resilience4j.bulkhead.Bulkhead;
import io.github.resilience4j.circuitbreaker.CircuitBreaker;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

import java.io.IOException;
import java.math.BigDecimal;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;
import java.util.Map;

/** Adaptador hacia el sistema de facturación homologado (RES-04), protegido con Resilience4j 2.2 (timeout 2 s, bulkhead 10). */
@Component
public class AdaptadorFacturacion {
    private final HttpClient http = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(1)).build();
    private final ObjectMapper om;
    private final String base;
    private final ResilienciaProveedor resiliencia;

    public AdaptadorFacturacion(ObjectMapper om,
                                @Value("${higiepro.facturacion-url}") String base,
                                @Value("${higiepro.resilience.timeout-ms:2000}") long timeoutMs,
                                @Value("${higiepro.resilience.bulkhead-max:10}") int bulkheadMax) {
        this.om = om;
        this.base = base;
        this.resiliencia = new ResilienciaProveedor("facturacion", timeoutMs, bulkheadMax);
    }

    public String urlSalud() { return base + "/salud"; }
    public CircuitBreaker circuitBreaker() { return resiliencia.circuitBreaker(); }
    public Bulkhead bulkhead() { return resiliencia.bulkhead(); }

    public String emitir(String pedidoCodigo, long clienteId, BigDecimal monto, String clave) throws Exception {
        String json = om.writeValueAsString(Map.of("pedido", pedidoCodigo, "cliente", clienteId, "monto", monto, "referencia", clave));
        return resiliencia.ejecutar(() -> {
            HttpRequest req = HttpRequest.newBuilder(URI.create(base + "/sunat/comprobantes")).timeout(resiliencia.timeout())
                    .header("Content-Type", "application/json").header("Idempotency-Key", clave)
                    .POST(HttpRequest.BodyPublishers.ofString(json)).build();
            HttpResponse<String> r = http.send(req, HttpResponse.BodyHandlers.ofString());
            if (r.statusCode() != 201 && r.statusCode() != 200) throw new IOException("Facturación respondió HTTP " + r.statusCode());
            JsonNode n = om.readTree(r.body());
            return n.path("serie").asText() + "-" + n.path("numero").asText();
        });
    }
}
