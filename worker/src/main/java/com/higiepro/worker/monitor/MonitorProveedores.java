package com.higiepro.worker.monitor;

import com.higiepro.worker.comun.EstadoFuentes;
import com.higiepro.worker.integracion.facturacion.AdaptadorFacturacion;
import com.higiepro.worker.integracion.mensajeria.PuertoMensajeria;
import com.higiepro.worker.integracion.mensajeria.SelectorMensajeria;
import io.github.resilience4j.circuitbreaker.CircuitBreaker;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

import java.net.ConnectException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.net.http.HttpTimeoutException;
import java.time.Duration;

/**
 * Health Endpoint Monitoring de los proveedores externos cada 10 s (ESC-ND-10): el tablero señala la fuente afectada
 * aunque no haya tráfico, muy por debajo del minuto exigido.
 */
@Component
public class MonitorProveedores {
    private final HttpClient http = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(1)).build();
    private final SelectorMensajeria mensajeria;
    private final AdaptadorFacturacion facturacion;
    private final EstadoFuentes fuentes;
    private final String inventarioSalud;

    public MonitorProveedores(SelectorMensajeria mensajeria, AdaptadorFacturacion facturacion, EstadoFuentes fuentes,
                              @Value("${higiepro.inventario-salud-url}") String inventarioSalud) {
        this.mensajeria = mensajeria;
        this.facturacion = facturacion;
        this.fuentes = fuentes;
        this.inventarioSalud = inventarioSalud;
    }

    @Scheduled(initialDelay = 5000, fixedDelay = 10_000)
    public void verificar() {
        PuertoMensajeria activo = mensajeria.activo();
        if (activo.urlSalud() != null) {
            sondear("MENSAJERIA", activo.nombre(), activo.urlSalud());
        } else {
            CircuitBreaker.State estado = activo.circuitBreaker().getState();
            if (estado == CircuitBreaker.State.CLOSED) {
                fuentes.ok("MENSAJERIA", activo.nombre() + ": operativo (circuito CLOSED)");
            } else {
                fuentes.falla("MENSAJERIA", "DEGRADADO", activo.nombre() + ": circuito " + estado.name());
            }
        }
        sondear("FACTURACION", "SUNAT_LOCAL", facturacion.urlSalud());
        sondear("INVENTARIO_LEGADO", "LEGADO", inventarioSalud);
    }

    private void sondear(String fuente, String proveedor, String url) {
        long t0 = System.nanoTime();
        try {
            HttpResponse<String> r = http.send(HttpRequest.newBuilder(URI.create(url)).timeout(Duration.ofSeconds(2)).GET().build(),
                    HttpResponse.BodyHandlers.ofString());
            long ms = (System.nanoTime() - t0) / 1_000_000;
            if (r.statusCode() != 200) {
                fuentes.falla(fuente, "NO_DISPONIBLE", proveedor + ": salud HTTP " + r.statusCode());
            } else if (ms > 1500) {
                fuentes.falla(fuente, "DEGRADADO", proveedor + ": responde lento (" + ms + " ms)");
            } else {
                fuentes.ok(fuente, proveedor + ": operativo (" + ms + " ms)");
            }
        } catch (HttpTimeoutException e) {
            fuentes.falla(fuente, "DEGRADADO", proveedor + ": sin respuesta en 2 s");
        } catch (ConnectException e) {
            fuentes.falla(fuente, "NO_DISPONIBLE", proveedor + ": conexión rechazada");
        } catch (Exception e) {
            fuentes.falla(fuente, "NO_DISPONIBLE", proveedor + ": " + e.getClass().getSimpleName());
        }
    }
}
