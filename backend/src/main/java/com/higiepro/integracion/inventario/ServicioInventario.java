package com.higiepro.integracion.inventario;

import com.higiepro.integracion.ConfigProveedores;
import com.higiepro.integracion.LogIntegracion;
import com.higiepro.integracion.api.PuertoInventario;
import io.github.resilience4j.bulkhead.Bulkhead;
import io.github.resilience4j.bulkhead.BulkheadConfig;
import io.github.resilience4j.bulkhead.BulkheadFullException;
import io.github.resilience4j.circuitbreaker.CallNotPermittedException;
import io.github.resilience4j.circuitbreaker.CircuitBreaker;
import io.github.resilience4j.circuitbreaker.CircuitBreakerConfig;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;

import java.net.ConnectException;
import java.net.http.HttpTimeoutException;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicLong;
import java.util.function.Function;
import java.util.stream.Collectors;

/**
 * Implementa el puerto de inventario aplicando T-PED-07: Bulkhead (máx. N llamadas simultáneas por réplica),
 * timeout de 2 s y disyuntor (Circuit Breaker). Elige el adaptador activo en ejecución.
 */
@Service
public class ServicioInventario implements PuertoInventario {
    private final Map<String, AdaptadorInventario> adaptadores;
    private final ConfigProveedores config;
    private final LogIntegracion log;
    private final Bulkhead bulkhead;
    private final CircuitBreaker circuito;
    private final Duration timeout;
    private final int limite;
    private final String instancia;
    private final AtomicInteger enCurso = new AtomicInteger();
    private final AtomicInteger maximoObservado = new AtomicInteger();
    private final AtomicLong llamadas = new AtomicLong();
    private final AtomicLong fallos = new AtomicLong();
    private final AtomicLong rechazadasBulkhead = new AtomicLong();

    public ServicioInventario(List<AdaptadorInventario> lista, ConfigProveedores config, LogIntegracion log,
                              @Value("${higiepro.inventario.timeout-ms}") long timeoutMs,
                              @Value("${higiepro.inventario.bulkhead-max}") int limite,
                              @Value("${higiepro.instancia}") String instancia) {
        this.adaptadores = lista.stream().collect(Collectors.toMap(AdaptadorInventario::nombre, Function.identity()));
        this.config = config;
        this.log = log;
        this.timeout = Duration.ofMillis(timeoutMs);
        this.limite = limite;
        this.instancia = instancia;
        this.bulkhead = Bulkhead.of("inventario", BulkheadConfig.custom()
                .maxConcurrentCalls(limite).maxWaitDuration(Duration.ofMillis(300)).build());
        this.circuito = CircuitBreaker.of("inventario", CircuitBreakerConfig.custom()
                .failureRateThreshold(50).slidingWindowSize(10).minimumNumberOfCalls(4)
                .waitDurationInOpenState(Duration.ofSeconds(15)).permittedNumberOfCallsInHalfOpenState(2).build());
    }

    private AdaptadorInventario activo() {
        String nombre = config.adaptadorActivo("INVENTARIO");
        AdaptadorInventario a = adaptadores.get(nombre == null ? "LEGADO" : nombre);
        return a != null ? a : adaptadores.get("LEGADO");
    }

    @Override
    public ConsultaFisico consultarFisico(List<String> skus, String sede) {
        AdaptadorInventario a = activo();
        long t0 = System.nanoTime();
        llamadas.incrementAndGet();
        try {
            Map<String, Integer> r = bulkhead.executeCallable(() -> circuito.executeCallable(() -> {
                int actual = enCurso.incrementAndGet();
                maximoObservado.accumulateAndGet(actual, Math::max);
                try {
                    return a.consultar(skus, sede, timeout);
                } finally {
                    enCurso.decrementAndGet();
                }
            }));
            long ms = (System.nanoTime() - t0) / 1_000_000;
            List<String> faltan = new ArrayList<>();
            for (String s : skus) if (!r.containsKey(s)) faltan.add(s);
            log.registrar("INVENTARIO", "CONSULTAR_FISICO", a.nombre(), "OK", ms, sede + " " + skus.size() + " SKU");
            return new ConsultaFisico(r, faltan, a.nombre(), ms, instancia);
        } catch (BulkheadFullException e) {
            rechazadasBulkhead.incrementAndGet();
            throw falla(a, t0, "BULKHEAD_LLENO", "Límite de " + limite + " llamadas simultáneas al inventario alcanzado en " + instancia);
        } catch (CallNotPermittedException e) {
            throw falla(a, t0, "CIRCUITO_ABIERTO", "Disyuntor abierto: el inventario falló repetidamente; se usa la copia local");
        } catch (HttpTimeoutException e) {
            throw falla(a, t0, "TIMEOUT", "El inventario no respondió en " + timeout.toMillis() + " ms");
        } catch (ConnectException e) {
            throw falla(a, t0, "NO_DISPONIBLE", "Conexión rechazada por el inventario");
        } catch (Exception e) {
            throw falla(a, t0, "ERROR", "Error del inventario: " + e.getMessage());
        }
    }

    private InventarioNoDisponibleException falla(AdaptadorInventario a, long t0, String resultado, String mensaje) {
        long ms = (System.nanoTime() - t0) / 1_000_000;
        fallos.incrementAndGet();
        log.registrar("INVENTARIO", "CONSULTAR_FISICO", a.nombre(), resultado, ms, mensaje);
        return new InventarioNoDisponibleException(resultado, mensaje, a.nombre(), ms);
    }

    @Override
    public void registrarSalida(String sku, String sede, int cantidad, String referencia) {
        AdaptadorInventario a = activo();
        long t0 = System.nanoTime();
        try {
            a.registrarSalida(sku, sede, cantidad, referencia, timeout);
            log.registrar("INVENTARIO", "REGISTRAR_SALIDA", a.nombre(), "OK", (System.nanoTime() - t0) / 1_000_000, sku + " x" + cantidad + " " + referencia);
        } catch (Exception e) {
            log.registrar("INVENTARIO", "REGISTRAR_SALIDA", a.nombre(), "ERROR", (System.nanoTime() - t0) / 1_000_000, sku + ": " + e.getMessage());
        }
    }

    @Override
    public EstadoAdaptador estado() {
        return new EstadoAdaptador(activo().nombre(), circuito.getState().name(), enCurso.get(), maximoObservado.get(),
                limite, llamadas.get(), fallos.get(), rechazadasBulkhead.get(), timeout.toMillis());
    }

    public CircuitBreaker circuitBreaker() {
        return circuito;
    }

    public Bulkhead bulkhead() {
        return bulkhead;
    }

    public void reiniciarMetricas() {
        maximoObservado.set(0);
        llamadas.set(0);
        fallos.set(0);
        rechazadasBulkhead.set(0);
        circuito.reset();
    }
}
