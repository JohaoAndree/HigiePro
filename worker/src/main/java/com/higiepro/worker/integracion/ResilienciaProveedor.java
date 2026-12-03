package com.higiepro.worker.integracion;

import io.github.resilience4j.bulkhead.Bulkhead;
import io.github.resilience4j.bulkhead.BulkheadConfig;
import io.github.resilience4j.circuitbreaker.CircuitBreaker;
import io.github.resilience4j.circuitbreaker.CircuitBreakerConfig;
import io.github.resilience4j.retry.Retry;
import io.github.resilience4j.retry.RetryConfig;
import io.github.resilience4j.timelimiter.TimeLimiter;
import io.github.resilience4j.timelimiter.TimeLimiterConfig;

import java.time.Duration;
import java.util.concurrent.Callable;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionException;

/** Encapsula Resilience4j 2.2 (Bulkhead, CircuitBreaker, Retry y TimeLimiter) para adaptadores ACL del worker. */
public class ResilienciaProveedor {
    private final String nombre;
    private final Duration timeout;
    private final Bulkhead bulkhead;
    private final CircuitBreaker circuitBreaker;
    private final Retry retry;
    private final TimeLimiter timeLimiter;

    public ResilienciaProveedor(String nombre, long timeoutMs, int bulkheadMax) {
        this.nombre = nombre;
        this.timeout = Duration.ofMillis(timeoutMs);
        this.bulkhead = Bulkhead.of(nombre, BulkheadConfig.custom()
                .maxConcurrentCalls(bulkheadMax).maxWaitDuration(Duration.ofMillis(300)).build());
        this.circuitBreaker = CircuitBreaker.of(nombre, CircuitBreakerConfig.custom()
                .failureRateThreshold(50).slidingWindowSize(10).minimumNumberOfCalls(4)
                .waitDurationInOpenState(Duration.ofSeconds(15)).permittedNumberOfCallsInHalfOpenState(2).build());
        this.retry = Retry.of(nombre, RetryConfig.custom()
                .maxAttempts(2).waitDuration(Duration.ofMillis(200)).build());
        this.timeLimiter = TimeLimiter.of(nombre, TimeLimiterConfig.custom()
                .timeoutDuration(this.timeout).build());
    }

    public <T> T ejecutar(Callable<T> accion) throws Exception {
        return retry.executeCallable(() -> bulkhead.executeCallable(() -> circuitBreaker.executeCallable(() ->
                timeLimiter.executeFutureSupplier(() -> CompletableFuture.supplyAsync(() -> {
                    try {
                        return accion.call();
                    } catch (Exception e) {
                        throw new CompletionException(e);
                    }
                })))));
    }

    public String nombre() { return nombre; }
    public Duration timeout() { return timeout; }
    public Bulkhead bulkhead() { return bulkhead; }
    public CircuitBreaker circuitBreaker() { return circuitBreaker; }
}
