package com.higiepro.worker.integracion.facturacion;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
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

/** Adaptador hacia el sistema de facturación homologado (RES-04). En la demo es un SIMULADOR local. */
@Component
public class AdaptadorFacturacion {
    private final HttpClient http = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(1)).build();
    private final ObjectMapper om;
    private final String base;

    public AdaptadorFacturacion(ObjectMapper om, @Value("${higiepro.facturacion-url}") String base) {
        this.om = om;
        this.base = base;
    }

    public String urlSalud() { return base + "/salud"; }

    public String emitir(String pedidoCodigo, long clienteId, BigDecimal monto, String clave) throws Exception {
        String json = om.writeValueAsString(Map.of("pedido", pedidoCodigo, "cliente", clienteId, "monto", monto, "referencia", clave));
        HttpRequest req = HttpRequest.newBuilder(URI.create(base + "/sunat/comprobantes")).timeout(Duration.ofSeconds(3))
                .header("Content-Type", "application/json").header("Idempotency-Key", clave)
                .POST(HttpRequest.BodyPublishers.ofString(json)).build();
        HttpResponse<String> r = http.send(req, HttpResponse.BodyHandlers.ofString());
        if (r.statusCode() != 201 && r.statusCode() != 200) throw new IOException("Facturación respondió HTTP " + r.statusCode());
        JsonNode n = om.readTree(r.body());
        return n.path("serie").asText() + "-" + n.path("numero").asText();
    }
}
