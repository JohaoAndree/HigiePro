package com.higiepro.worker.outbox;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.higiepro.worker.comun.EstadoFuentes;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

import java.time.OffsetDateTime;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicLong;

/**
 * OutboxPollerService (7.2 §4): cada 1 s lee eventos PENDIENTE de las bandejas de salida de CRM, Pedidos y Atención,
 * los entrega a cada consumidor interesado (con deduplicación centralizada por evento) y los marca PROCESADO.
 * Entrega al-menos-una-vez + consumidores idempotentes = sin pérdidas ni duplicados (ESC-ND-05, ESC-CRM-10).
 */
@Service
public class OutboxPollerService {
    private static final Logger log = LoggerFactory.getLogger(OutboxPollerService.class);
    private static final List<String> ESQUEMAS = List.of("crm", "pedidos", "atencion");

    private final JdbcTemplate jdbc;
    private final ObjectMapper om;
    private final List<ConsumidorEventos> consumidores;
    private final EstadoFuentes fuentes;
    private final TransactionTemplate tx;
    private final int retencionDias;
    private final AtomicLong procesados = new AtomicLong();
    private final Map<String, AtomicLong> duplicadosPorConsumidor = new ConcurrentHashMap<>();
    private final Map<String, AtomicLong> aplicadosPorConsumidor = new ConcurrentHashMap<>();
    private volatile OffsetDateTime ultimoSondeo;
    private volatile Map<String, Object> ultimoBacklog = Map.of();

    public OutboxPollerService(JdbcTemplate jdbc, ObjectMapper om, List<ConsumidorEventos> consumidores,
                               EstadoFuentes fuentes, PlatformTransactionManager tm,
                               @Value("${higiepro.outbox.retencion-dias:7}") int retencionDias) {
        this.jdbc = jdbc;
        this.om = om;
        this.consumidores = consumidores;
        this.fuentes = fuentes;
        this.tx = new TransactionTemplate(tm);
        this.retencionDias = Math.max(1, retencionDias);
    }

    @Scheduled(initialDelay = 3000, fixedDelay = 1000)
    public void sondear() {
        int procesadosCiclo = 0;
        for (String esquema : ESQUEMAS) {
            List<Evento> eventos = jdbc.query("SELECT id, tipo_evento, version_payload, agregado_id, payload::text, creado_en, reprocesos FROM " + esquema
                    + ".outbox_evento WHERE estado = 'PENDIENTE' ORDER BY creado_en LIMIT 50", (rs, i) -> {
                try {
                    return new Evento(esquema, rs.getObject(1, UUID.class), rs.getString(2), rs.getInt(3), rs.getString(4), om.readTree(rs.getString(5)),
                            rs.getObject(6, OffsetDateTime.class), rs.getInt(7));
                } catch (Exception e) {
                    throw new IllegalStateException("Payload inválido en " + esquema + ": " + e.getMessage(), e);
                }
            });
            for (Evento e : eventos) {
                try {
                    if (e.versionPayload() != 1) {
                        log.error("Evento {} {} con versión de payload no soportada: {}", e.tipo(), e.id(), e.versionPayload());
                        throw new IllegalArgumentException("Versión de payload no soportada: " + e.versionPayload());
                    }
                    for (ConsumidorEventos c : consumidores) {
                        if (c.interesa(e.tipo())) entregar(c, e);
                    }
                    jdbc.update("UPDATE " + esquema + ".outbox_evento SET estado = 'PROCESADO', publicado_en = clock_timestamp(), intentos = intentos + 1, ultimo_error = NULL "
                            + "WHERE id = ? AND estado = 'PENDIENTE'", e.id());
                    procesadosCiclo++;
                    procesados.incrementAndGet();
                } catch (RuntimeException ex) {
                    String msg = ex.getMessage() == null ? ex.getClass().getSimpleName() : ex.getMessage();
                    jdbc.update("UPDATE " + esquema + ".outbox_evento SET intentos = intentos + 1, ultimo_error = ? WHERE id = ?",
                            msg.length() > 500 ? msg.substring(0, 500) : msg, e.id());
                    log.warn("Evento {} {} no se pudo entregar (se reintentará): {}", e.tipo(), e.id(), msg);
                }
            }
        }
        ultimoSondeo = OffsetDateTime.now();
        latido(procesadosCiclo);
    }

    private void entregar(ConsumidorEventos c, Evento e) {
        tx.executeWithoutResult(st -> {
            int nuevo = jdbc.update("INSERT INTO integracion.consumidor_evento_procesado (evento_id, consumidor) VALUES (?, ?) ON CONFLICT (evento_id, consumidor) DO NOTHING",
                    e.id(), c.nombre());
            if (nuevo == 1) {
                c.procesar(e);
                aplicadosPorConsumidor.computeIfAbsent(c.nombre(), k -> new AtomicLong()).incrementAndGet();
            } else {
                duplicadosPorConsumidor.computeIfAbsent(c.nombre(), k -> new AtomicLong()).incrementAndGet();
                log.info("Evento {} ({}) ya procesado por {}: se ignora (deduplicación)", e.id(), e.tipo(), c.nombre());
            }
        });
    }

    private void latido(int publicados) {
        try {
            Map<String, Object> backlog = new LinkedHashMap<>();
            long total = 0;
            double masAntiguo = 0;
            for (String esquema : ESQUEMAS) {
                Map<String, Object> f = jdbc.queryForMap("SELECT count(*) AS n, coalesce(extract(epoch FROM (clock_timestamp() - min(creado_en))), 0) AS edad FROM "
                        + esquema + ".outbox_evento WHERE estado = 'PENDIENTE'");
                long n = ((Number) f.get("n")).longValue();
                double edad = ((Number) f.get("edad")).doubleValue();
                backlog.put(esquema, n);
                total += n;
                masAntiguo = Math.max(masAntiguo, edad);
            }
            backlog.put("total", total);
            backlog.put("masAntiguoSegundos", Math.round(masAntiguo));
            ultimoBacklog = backlog;
            String detalle = "Pendientes: " + total + (total > 0 ? " (el más antiguo hace " + Math.round(masAntiguo) + " s)" : "") + "; publicados en el último ciclo: " + publicados;
            if (masAntiguo > 30) {
                fuentes.falla("PROCESADOR_EVENTOS", "DEGRADADO", detalle);
            } else {
                fuentes.ok("PROCESADOR_EVENTOS", detalle);
            }
        } catch (RuntimeException e) {
            log.warn("No se pudo registrar el latido: {}", e.getMessage());
        }
    }

    /** Purga programada de eventos PROCESADO con antigüedad superior a retencion-dias para retirar PII (V-21). */
    @Scheduled(cron = "${higiepro.outbox.purga-cron:0 0 3 * * *}")
    public void purgarPii() {
        int totalDepurados = 0;
        Map<String, Integer> porEsquema = new LinkedHashMap<>();
        for (String esquema : ESQUEMAS) {
            int n = jdbc.update("DELETE FROM " + esquema + ".outbox_evento "
                    + "WHERE estado = 'PROCESADO' AND publicado_en < clock_timestamp() - make_interval(days => ?)", retencionDias);
            porEsquema.put(esquema, n);
            totalDepurados += n;
        }
        log.info("{\"evento\":\"OUTBOX_PURGA_PII\",\"retencionDias\":{},\"totalDepurados\":{},\"porEsquema\":{\"crm\":{},\"pedidos\":{},\"atencion\":{}}}",
                retencionDias, totalDepurados, porEsquema.get("crm"), porEsquema.get("pedidos"), porEsquema.get("atencion"));
    }

    public Map<String, Object> estado() {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("ultimoSondeo", ultimoSondeo);
        m.put("eventosPublicados", procesados.get());
        m.put("aplicadosPorConsumidor", aplicadosPorConsumidor);
        m.put("duplicadosIgnoradosPorConsumidor", duplicadosPorConsumidor);
        m.put("backlog", ultimoBacklog);
        return m;
    }
}
