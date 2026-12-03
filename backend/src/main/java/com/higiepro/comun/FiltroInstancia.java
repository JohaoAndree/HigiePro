package com.higiepro.comun;

import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.core.Ordered;
import org.springframework.core.annotation.Order;
import org.springframework.stereotype.Component;
import org.springframework.web.filter.OncePerRequestFilter;

import java.io.IOException;
import java.time.Instant;
import java.util.UUID;

/**
 * Agrega a cada respuesta la réplica que atendió (X-Instancia), el instante de recepción
 * (X-Recibido-En, microsegundos desde epoch) y un identificador de solicitud (X-Solicitud-Id).
 * Permite demostrar concurrencia real y el balanceo entre réplicas.
 */
@Component
@Order(Ordered.HIGHEST_PRECEDENCE)
public class FiltroInstancia extends OncePerRequestFilter {
    private static final Logger log = LoggerFactory.getLogger(FiltroInstancia.class);
    private final Instancia instancia;

    public FiltroInstancia(Instancia instancia) {
        this.instancia = instancia;
    }

    @Override
    protected void doFilterInternal(HttpServletRequest req, HttpServletResponse res, FilterChain chain)
            throws ServletException, IOException {
        Instant recibido = Instant.now();
        long micros = recibido.getEpochSecond() * 1_000_000L + recibido.getNano() / 1_000L;
        String solicitudId = req.getHeader("X-Solicitud-Id");
        if (solicitudId == null || solicitudId.isBlank() || solicitudId.length() > 80) {
            solicitudId = UUID.randomUUID().toString();
        }
        res.setHeader("X-Instancia", instancia.nombre());
        res.setHeader("X-Recibido-En", Long.toString(micros));
        res.setHeader("X-Solicitud-Id", solicitudId);
        req.setAttribute("higiepro.solicitudId", solicitudId);
        long t0 = System.nanoTime();
        try {
            chain.doFilter(req, res);
        } finally {
            long ms = (System.nanoTime() - t0) / 1_000_000L;
            if (req.getRequestURI().startsWith("/api/") && ms > 1500) {
                log.warn("Solicitud lenta {} {} -> {} en {} ms (id {})", req.getMethod(), req.getRequestURI(), res.getStatus(), ms, solicitudId);
            }
        }
    }
}
