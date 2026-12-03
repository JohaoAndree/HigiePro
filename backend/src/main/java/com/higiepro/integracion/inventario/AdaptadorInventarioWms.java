package com.higiepro.integracion.inventario;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

import java.io.IOException;
import java.net.URI;
import java.net.URLEncoder;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;

/**
 * Segundo adaptador compatible: un WMS "nuevo" con API REST/JSON distinta (ESCC-17).
 * Cumple el mismo contrato AdaptadorInventario; cambiarlo no toca Pedidos ni E-commerce.
 */
@Component
public class AdaptadorInventarioWms implements AdaptadorInventario {
    private final HttpClient http = HttpClient.newBuilder().connectTimeout(Duration.ofMillis(1000)).build();
    private final ObjectMapper om;
    private final String base;

    public AdaptadorInventarioWms(ObjectMapper om, @Value("${higiepro.inventario.wms-url}") String base) {
        this.om = om;
        this.base = base;
    }

    @Override
    public String nombre() { return "WMS"; }

    @Override
    public Map<String, Integer> consultar(List<String> skus, String sede, Duration timeout) throws Exception {
        String params = skus.stream().map(s -> "sku=" + URLEncoder.encode(s, StandardCharsets.UTF_8)).collect(Collectors.joining("&"));
        HttpRequest req = HttpRequest.newBuilder(URI.create(base + "/wms/v2/stock?site=" + sede + "&" + params))
                .timeout(timeout).header("Accept", "application/json").GET().build();
        HttpResponse<String> r = http.send(req, HttpResponse.BodyHandlers.ofString());
        if (r.statusCode() != 200) throw new IOException("WMS respondió HTTP " + r.statusCode());
        JsonNode raiz = om.readTree(r.body());
        Map<String, Integer> resultado = new HashMap<>();
        for (JsonNode item : raiz.path("items")) {
            resultado.put(item.path("sku").asText(), item.path("onHand").asInt());
        }
        return resultado;
    }

    @Override
    public void registrarSalida(String sku, String sede, int cantidad, String referencia, Duration timeout) throws Exception {
        String json = om.writeValueAsString(Map.of("sku", sku, "site", sede, "qty", -cantidad, "type", "DISPATCH", "reference", referencia));
        HttpRequest req = HttpRequest.newBuilder(URI.create(base + "/wms/v2/movements"))
                .timeout(timeout).header("Content-Type", "application/json").POST(HttpRequest.BodyPublishers.ofString(json)).build();
        HttpResponse<String> r = http.send(req, HttpResponse.BodyHandlers.ofString());
        if (r.statusCode() >= 300) throw new IOException("WMS rechazó el movimiento: HTTP " + r.statusCode());
    }
}
