package com.higiepro.integracion;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.higiepro.integracion.inventario.ServicioInventario;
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
import java.util.Map;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;

/**
 * Monitor de alertas externas (DEC-IT3-03, V-22): registra listeners sobre CircuitBreaker y Bulkhead de
 * Resilience4j, emite logs JSON estructurados de nivel ERROR ante fallos consecutivos o apertura de circuito
 * y expone un HealthIndicator en Actuator que refleja degradación en <= 1 min.
 */
@Component("alertasExternas")
public class MonitorAlertasExternas implements HealthIndicator {
    private static final Logger log = LoggerFactory.getLogger(MonitorAlertasExternas.class);
    private static final Duration VENTANA_DEGRADACION = Duration.ofSeconds(60);
    private static final int UMBRAL_FALLOS_CONSECUTIVOS = 3;

    private final ServicioInventario servicioInventario;
    private final ObjectMapper om;
    private final AtomicInteger fallosConsecutivos = new AtomicInteger();
    private final AtomicReference<Instant> ultimaAlertaEn = new AtomicReference<>();
    private final AtomicReference<String> ultimoMotivo = new AtomicReference<>();

    public MonitorAlertasExternas(ServicioInventario servicioInventario, ObjectMapper om) {
        this.servicioInventario = servicioInventario;
        this.om = om;
        registrarListeners(servicioInventario.circuitBreaker(), servicioInventario.bulkhead());
    }

    private void registrarListeners(CircuitBreaker cb, Bulkhead bh) {
        cb.getEventPublisher()
                .onSuccess(ev -> fallosConsecutivos.set(0))
                .onError(ev -> {
                    int n = fallosConsecutivos.incrementAndGet();
                    if (n >= UMBRAL_FALLOS_CONSECUTIVOS) {
                        emitirAlerta("INVENTARIO", "FALLOS_CONSECUTIVOS", cb.getState().name(),
                                "Fallos consecutivos: " + n + " (" + ev.getThrowable().getClass().getSimpleName() + ")");
                    }
                })
                .onStateTransition(ev -> {
                    CircuitBreaker.State destino = ev.getStateTransition().getToState();
                    if (destino == CircuitBreaker.State.OPEN || destino == CircuitBreaker.State.HALF_OPEN) {
                        emitirAlerta("INVENTARIO", "CIRCUITO_" + destino.name(), destino.name(),
                                "Transición de circuito: " + ev.getStateTransition());
                    } else if (destino == CircuitBreaker.State.CLOSED) {
                        fallosConsecutivos.set(0);
                    }
                })
                .onCallNotPermitted(ev -> emitirAlerta("INVENTARIO", "CIRCUITO_ABIERTO", cb.getState().name(),
                        "Llamada rechazada por CircuitBreaker abierto"));

        bh.getEventPublisher()
                .onCallRejected(ev -> emitirAlerta("INVENTARIO", "BULKHEAD_LLENO", cb.getState().name(),
                        "Llamada rechazada por saturación de Bulkhead"));
    }

    private void emitirAlerta(String proveedor, String evento, String estadoCircuito, String detalle) {
        Instant ahora = Instant.now();
        ultimaAlertaEn.set(ahora);
        ultimoMotivo.set(evento + ": " + detalle);
        Map<String, Object> payload = new LinkedHashMap<>();
        payload.put("timestamp", ahora.toString());
        payload.put("proveedor", proveedor);
        payload.put("evento", evento);
        payload.put("estadoCircuito", estadoCircuito);
        payload.put("fallosConsecutivos", fallosConsecutivos.get());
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
        CircuitBreaker.State estado = servicioInventario.circuitBreaker().getState();
        int fallos = fallosConsecutivos.get();
        Instant alerta = ultimaAlertaEn.get();
        boolean alertaReciente = alerta != null && Duration.between(alerta, Instant.now()).compareTo(VENTANA_DEGRADACION) <= 0;
        boolean degradado = estado == CircuitBreaker.State.OPEN
                || estado == CircuitBreaker.State.HALF_OPEN
                || fallos >= UMBRAL_FALLOS_CONSECUTIVOS
                || alertaReciente;

        Health.Builder builder = Health.up().withDetail("estadoProveedores", degradado ? "DEGRADADO" : "OK");
        builder.withDetail("proveedor", "INVENTARIO")
                .withDetail("estadoCircuito", estado.name())
                .withDetail("fallosConsecutivos", fallos);
        if (alerta != null) builder.withDetail("ultimaAlertaEn", alerta.toString());
        if (ultimoMotivo.get() != null) builder.withDetail("ultimoMotivo", ultimoMotivo.get());
        return builder.build();
    }
}
