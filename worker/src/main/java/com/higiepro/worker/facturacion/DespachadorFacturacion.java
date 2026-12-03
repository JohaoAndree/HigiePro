package com.higiepro.worker.facturacion;

import com.higiepro.worker.comun.EstadoFuentes;
import com.higiepro.worker.comun.Parametros;
import com.higiepro.worker.integracion.facturacion.AdaptadorFacturacion;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

import java.math.BigDecimal;
import java.net.ConnectException;
import java.net.http.HttpTimeoutException;
import java.time.Duration;
import java.util.List;
import java.util.Map;

/** Envía las solicitudes de facturación pendientes con el mismo calendario de reintentos (RES-04, ESCC-12). */
@Component
public class DespachadorFacturacion {
    private static final Logger log = LoggerFactory.getLogger(DespachadorFacturacion.class);
    private final JdbcTemplate jdbc;
    private final AdaptadorFacturacion adaptador;
    private final Parametros parametros;
    private final EstadoFuentes fuentes;
    private final double relojFactor;

    public DespachadorFacturacion(JdbcTemplate jdbc, AdaptadorFacturacion adaptador, Parametros parametros,
                                  EstadoFuentes fuentes, @Value("${higiepro.reloj.factor:1}") double relojFactor) {
        this.jdbc = jdbc;
        this.adaptador = adaptador;
        this.parametros = parametros;
        this.fuentes = fuentes;
        this.relojFactor = Math.max(1.0, relojFactor);
    }

    @Scheduled(initialDelay = 5000, fixedDelay = 2000)
    public void despachar() {
        jdbc.update("UPDATE integracion.solicitud_facturacion SET estado = 'PENDIENTE_REINTENTO', actualizado_en = clock_timestamp() "
                + "WHERE estado = 'ENVIANDO' AND actualizado_en < clock_timestamp() - interval '60 seconds'");
        List<Map<String, Object>> lote = jdbc.queryForList("""
                UPDATE integracion.solicitud_facturacion SET estado = 'ENVIANDO', actualizado_en = clock_timestamp()
                WHERE id IN (SELECT id FROM integracion.solicitud_facturacion WHERE estado IN ('PENDIENTE','PENDIENTE_REINTENTO')
                             AND proximo_intento_en <= clock_timestamp() ORDER BY proximo_intento_en LIMIT 10 FOR UPDATE SKIP LOCKED)
                RETURNING id, pedido_codigo, cliente_id, monto, intentos""");
        for (Map<String, Object> s : lote) {
            long id = ((Number) s.get("id")).longValue();
            int intento = ((Number) s.get("intentos")).intValue() + 1;
            try {
                String comprobante = adaptador.emitir(String.valueOf(s.get("pedido_codigo")), ((Number) s.get("cliente_id")).longValue(),
                        (BigDecimal) s.get("monto"), "fact-" + id);
                jdbc.update("UPDATE integracion.solicitud_facturacion SET estado = 'EMITIDA', intentos = ?, comprobante = ?, emitido_en = clock_timestamp(), ultimo_error = NULL, "
                        + "actualizado_en = clock_timestamp() WHERE id = ?", intento, comprobante, id);
                fuentes.ok("FACTURACION", "Último comprobante " + comprobante + " para " + s.get("pedido_codigo"));
            } catch (Exception e) {
                String motivo = e instanceof ConnectException ? "Facturación no disponible (conexión rechazada)"
                        : e instanceof HttpTimeoutException ? "Facturación lenta: sin respuesta en 2 s" : e.getMessage();
                if (intento >= parametros.maximoIntentos()) {
                    jdbc.update("UPDATE integracion.solicitud_facturacion SET estado = 'FALLIDA', intentos = ?, ultimo_error = ?, actualizado_en = clock_timestamp() WHERE id = ?",
                            intento, motivo, id);
                } else {
                    List<Integer> cal = parametros.calendarioMinutos();
                    int minutos = cal.get(Math.min(intento, cal.size()) - 1);
                    Duration espera = Duration.ofSeconds(Math.max(1, Math.round(minutos * 60 / relojFactor)));
                    jdbc.update("UPDATE integracion.solicitud_facturacion SET estado = 'PENDIENTE_REINTENTO', intentos = ?, ultimo_error = ?, "
                            + "proximo_intento_en = clock_timestamp() + make_interval(secs => ?), actualizado_en = clock_timestamp() WHERE id = ?",
                            intento, motivo, (double) espera.toSeconds(), id);
                }
                fuentes.falla("FACTURACION", e instanceof HttpTimeoutException ? "DEGRADADO" : "NO_DISPONIBLE", motivo);
                log.info("Facturación de {} intento {} falló: {}", s.get("pedido_codigo"), intento, motivo);
            }
        }
    }
}
