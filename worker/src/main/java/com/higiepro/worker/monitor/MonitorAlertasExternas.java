package com.higiepro.worker.monitor;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.higiepro.worker.integracion.facturacion.AdaptadorFacturacion;
import com.higiepro.worker.integracion.inventario.AdaptadorInventario;
import com.higiepro.worker.integracion.mensajeria.PuertoMensajeria;
import io.github.resilience4j.bulkhead.Bulkhead;
import io.github.resilience4j.circuitbreaker.CircuitBreaker;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.actuate.health.Health;
import org.springframework.boot.actuate.health.HealthIndicator;
import org.springframework.stereotype.Component;

import java.time.Duration;
import java.time.Instant;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;

/**
 * Monitor de alertas externas del worker (DEC-IT3-03, V-22): escucha CircuitBreaker y Bulkhead de inventario,
 * facturación y mensajería, emite logs JSON estructurados de nivel ERROR y expone un HealthIndicator en Actuator.
 */
@Component("alertasExternas")
public class MonitorAlertasExternas implements HealthIndicator {
    private static final Logger log = LoggerFactory.getLogger(MonitorAlertasExternas.class);
    private static final Duration VENTANA_DEGRADACION = Duration.ofSeconds(60);
    private static final int UMBRAL_FALLOS_CONSECUTIVOS = 3;

    private final ObjectMapper om;
    private final Map<String, CircuitBreaker> circuitos = new LinkedHashMap<>();
    private final Map<String, AtomicInteger> fallosPorProveedor = new ConcurrentHashMap<>();
    private final AtomicReference<Instant> ultimaAlertaEn = new AtomicReference<>();
    private final AtomicReference<String> ultimoMotivo = new AtomicReference<>();

    public MonitorAlertasExternas(ObjectMapper om, AdaptadorInventario inventario,
                                  AdaptadorFacturacion facturacion, List<PuertoMensajeria> mensajeria) {
        this.om = om;
        registrar("INVENTARIO", inventario.circuitBreaker(), inventario.bulkhead());
        registrar("FACTURACION", facturacion.circuitBreaker(), facturacion.bulkhead());
        for (PuertoMensajeria p : mensajeria) {
            registrar(p.nombre(), p.circuitBreaker(), p.bulkhead());
        }
    }

    private void registrar(String proveedor, CircuitBreaker cb, Bulkhead bh) {
        circuitos.put(proveedor, cb);
        AtomicInteger fallos = fallosPorProveedor.computeIfAbsent(proveedor, k -> new AtomicInteger());
        cb.getEventPublisher()
                .onSuccess(ev -> fallos.set(0))
                .onError(ev -> {
                    int n = fallos.incrementAndGet();
                    if (n >= UMBRAL_FALLOS_CONSECUTIVOS) {
                        emitirAlerta(proveedor, "FALLOS_CONSECUTIVOS", cb.getState().name(), n,
                                "Fallos consecutivos: " + n + " (" + ev.getThrowable().getClass().getSimpleName() + ")");
                    }
                })
                .onStateTransition(ev -> {
                    CircuitBreaker.State destino = ev.getStateTransition().getToState();
                    if (destino == CircuitBreaker.State.OPEN || destino == CircuitBreaker.State.HALF_OPEN) {
                        emitirAlerta(proveedor, "CIRCUITO_" + destino.name(), destino.name(), fallos.get(),
                                "Transición de circuito: " + ev.getStateTransition());
                    } else if (destino == CircuitBreaker.State.CLOSED) {
                        fallos.set(0);
                    }
                })
                .onCallNotPermitted(ev -> emitirAlerta(proveedor, "CIRCUITO_ABIERTO", cb.getState().name(),
                        fallos.get(), "Llamada rechazada por CircuitBreaker abierto"));

        bh.getEventPublisher()
                .onCallRejected(ev -> emitirAlerta(proveedor, "BULKHEAD_LLENO", cb.getState().name(),
                        fallos.get(), "Llamada rechazada por saturación de Bulkhead"));
    }

    private void emitirAlerta(String proveedor, String evento, String estadoCircuito, int fallos, String detalle) {
        Instant ahora = Instant.now();
        ultimaAlertaEn.set(ahora);
        ultimoMotivo.set(proveedor + " -> " + evento + ": " + detalle);
        Map<String, Object> payload = new LinkedHashMap<>();
        payload.put("timestamp", ahora.toString());
        payload.put("proveedor", proveedor);
        payload.put("evento", evento);
        payload.put("estadoCircuito", estadoCircuito);
        payload.put("fallosConsecutivos", fallos);
        payload.put("detalle", detalle);
        try {
            log.error("{}", om.writeValueAsString(payload));
        } catch (JsonProcessingException e) {
            log.error("{\"timestamp\":\"{}\",\"proveedor\":\"{}\",\"evento\":\"{}\",\"detalle\":\"{}\"}",
                    ahora, proveedor, evento, detalle);
        }
    }

    @Override
    public Health health() {
        Map<String, String> estados = new LinkedHashMap<>();
        boolean circuitoDegradado = false;
        for (Map.Entry<String, CircuitBreaker> e : circuitos.entrySet()) {
            CircuitBreaker.State st = e.getValue().getState();
            estados.put(e.getKey(), st.name());
            if (st == CircuitBreaker.State.OPEN || st == CircuitBreaker.State.HALF_OPEN) {
                circuitoDegradado = true;
            }
        }
        boolean fallosAltos = fallosPorProveedor.values().stream().anyMatch(v -> v.get() >= UMBRAL_FALLOS_CONSECUTIVOS);
        Instant alerta = ultimaAlertaEn.get();
        boolean alertaReciente = alerta != null && Duration.between(alerta, Instant.now()).compareTo(VENTANA_DEGRADACION) <= 0;

        boolean degradado = circuitoDegradado || fallosAltos || alertaReciente;
        Health.Builder builder = Health.up().withDetail("estadoProveedores", degradado ? "DEGRADADO" : "OK");
        builder.withDetail("circuitos", estados);
        if (alerta != null) builder.withDetail("ultimaAlertaEn", alerta.toString());
        if (ultimoMotivo.get() != null) builder.withDetail("ultimoMotivo", ultimoMotivo.get());
        return builder.build();
    }
}
