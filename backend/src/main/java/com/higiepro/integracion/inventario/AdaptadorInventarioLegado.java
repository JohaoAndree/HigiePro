package com.higiepro.integracion.inventario;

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

/**
 * Adaptador hacia el sistema de inventario ACTUAL (legado, no modificable — RES-09).
 * Traduce el formato nativo de texto "CODIGO|ALMACEN|CANTIDAD" (cantidad con 5 dígitos) al modelo interno.
 */
@Component
public class AdaptadorInventarioLegado implements AdaptadorInventario {
    private final HttpClient http = HttpClient.newBuilder().connectTimeout(Duration.ofMillis(1000)).build();
    private final String base;

    public AdaptadorInventarioLegado(@Value("${higiepro.inventario.legado-url}") String base) {
        this.base = base;
    }

    @Override
    public String nombre() { return "LEGADO"; }

    static String almacen(String sede) {
        return "AREQUIPA".equals(sede) ? "AQP" : "LIM";
    }

    @Override
    public Map<String, Integer> consultar(List<String> skus, String sede, Duration timeout) throws Exception {
        String codigos = URLEncoder.encode(String.join(",", skus), StandardCharsets.UTF_8);
        HttpRequest req = HttpRequest.newBuilder(URI.create(base + "/legado/existencias?almacen=" + almacen(sede) + "&codigos=" + codigos))
                .timeout(timeout).header("Accept", "text/plain").GET().build();
        HttpResponse<String> r = http.send(req, HttpResponse.BodyHandlers.ofString());
        if (r.statusCode() != 200) throw new IOException("Inventario legado respondió HTTP " + r.statusCode());
        Map<String, Integer> resultado = new HashMap<>();
        for (String linea : r.body().split("\\R")) {
            String[] p = linea.trim().split("\\|");
            if (p.length >= 3 && !p[0].isBlank()) {
                resultado.put(p[0].trim(), Integer.parseInt(p[2].trim()));
            }
        }
        return resultado;
    }

    @Override
    public void registrarSalida(String sku, String sede, int cantidad, String referencia, Duration timeout) throws Exception {
        String cuerpo = sku + "|" + almacen(sede) + "|" + String.format("%05d", cantidad) + "|" + referencia;
        HttpRequest req = HttpRequest.newBuilder(URI.create(base + "/legado/salidas"))
                .timeout(timeout).header("Content-Type", "text/plain").POST(HttpRequest.BodyPublishers.ofString(cuerpo)).build();
        HttpResponse<String> r = http.send(req, HttpResponse.BodyHandlers.ofString());
        if (r.statusCode() >= 300) throw new IOException("Inventario legado rechazó la salida: HTTP " + r.statusCode());
    }
}
