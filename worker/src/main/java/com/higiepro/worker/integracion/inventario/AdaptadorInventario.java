package com.higiepro.worker.integracion.inventario;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.higiepro.worker.comun.Parametros;
import io.github.resilience4j.bulkhead.Bulkhead;
import io.github.resilience4j.bulkhead.BulkheadConfig;
import io.github.resilience4j.circuitbreaker.CircuitBreaker;
import io.github.resilience4j.circuitbreaker.CircuitBreakerConfig;
import io.github.resilience4j.retry.Retry;
import io.github.resilience4j.retry.RetryConfig;
import io.github.resilience4j.timelimiter.TimeLimiter;
import io.github.resilience4j.timelimiter.TimeLimiterConfig;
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
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionException;
import java.util.stream.Collectors;

/**
 * Adaptador ACL de inventario en worker para SincronizadorStockJob (RES-09, V-20), protegido con
 * Resilience4j 2.2 (Bulkhead 10, Timeout 2 s, CircuitBreaker y Retry).
 */
@Component
public class AdaptadorInventario {
    public record ConsultaFisico(Map<String, Integer> fisicoPorSku, String adaptador) {}

    private final HttpClient http = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(1)).build();
    private final ObjectMapper om;
    private final Parametros parametros;
    private final String legadoUrl;
    private final String wmsUrl;
    private final Duration timeout;
    private final Bulkhead bulkhead;
    private final CircuitBreaker circuitBreaker;
    private final Retry retry;
    private final TimeLimiter timeLimiter;

    public AdaptadorInventario(ObjectMapper om, Parametros parametros,
                               @Value("${higiepro.inventario.legado-url:http://localhost:7001}") String legadoUrl,
                               @Value("${higiepro.inventario.wms-url:http://localhost:7002}") String wmsUrl,
                               @Value("${higiepro.resilience.timeout-ms:2000}") long timeoutMs,
                               @Value("${higiepro.resilience.bulkhead-max:10}") int bulkheadMax) {
        this.om = om;
        this.parametros = parametros;
        this.legadoUrl = legadoUrl;
        this.wmsUrl = wmsUrl;
        this.timeout = Duration.ofMillis(timeoutMs);
        this.bulkhead = Bulkhead.of("inventario-worker", BulkheadConfig.custom()
                .maxConcurrentCalls(bulkheadMax).maxWaitDuration(Duration.ofMillis(300)).build());
        this.circuitBreaker = CircuitBreaker.of("inventario-worker", CircuitBreakerConfig.custom()
                .failureRateThreshold(50).slidingWindowSize(10).minimumNumberOfCalls(4)
                .waitDurationInOpenState(Duration.ofSeconds(15)).permittedNumberOfCallsInHalfOpenState(2).build());
        this.retry = Retry.of("inventario-worker", RetryConfig.custom()
                .maxAttempts(2).waitDuration(Duration.ofMillis(200)).build());
        this.timeLimiter = TimeLimiter.of("inventario-worker", TimeLimiterConfig.custom()
                .timeoutDuration(this.timeout).build());
    }

    public ConsultaFisico consultarFisico(List<String> skus, String sede) throws Exception {
        String activo = parametros.adaptadorActivo("INVENTARIO");
        String adaptador = activo == null ? "LEGADO" : activo;
        return retry.executeCallable(() -> bulkhead.executeCallable(() -> circuitBreaker.executeCallable(() ->
                timeLimiter.executeFutureSupplier(() -> CompletableFuture.supplyAsync(() -> {
                    try {
                        Map<String, Integer> mapa = "WMS".equalsIgnoreCase(adaptador)
                                ? consultarWms(skus, sede)
                                : consultarLegado(skus, sede);
                        return new ConsultaFisico(mapa, adaptador);
                    } catch (Exception e) {
                        throw new CompletionException(e);
                    }
                })))));
    }

    private Map<String, Integer> consultarLegado(List<String> skus, String sede) throws Exception {
        String almacen = "AREQUIPA".equals(sede) ? "AQP" : "LIM";
        String codigos = URLEncoder.encode(String.join(",", skus), StandardCharsets.UTF_8);
        HttpRequest req = HttpRequest.newBuilder(URI.create(legadoUrl + "/legado/existencias?almacen=" + almacen + "&codigos=" + codigos))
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

    private Map<String, Integer> consultarWms(List<String> skus, String sede) throws Exception {
        String params = skus.stream().map(s -> "sku=" + URLEncoder.encode(s, StandardCharsets.UTF_8)).collect(Collectors.joining("&"));
        HttpRequest req = HttpRequest.newBuilder(URI.create(wmsUrl + "/wms/v2/stock?site=" + sede + "&" + params))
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

    public CircuitBreaker circuitBreaker() { return circuitBreaker; }
    public Bulkhead bulkhead() { return bulkhead; }
}
