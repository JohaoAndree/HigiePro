package com.higiepro.worker.notificaciones;

import com.higiepro.worker.comun.EstadoFuentes;
import com.higiepro.worker.comun.Parametros;
import com.higiepro.worker.integracion.mensajeria.PuertoMensajeria;
import com.higiepro.worker.integracion.mensajeria.SelectorMensajeria;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;

import java.net.ConnectException;
import java.net.http.HttpTimeoutException;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.Callable;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;

/**
 * DespachadorNotificacionesService (7.2 §4): toma hasta 20 notificaciones vencidas (prioridad transaccional),
 * las envía en paralelo por el proveedor activo y registra cada intento en la bitácora (ESC-ND-08).
 * Estados visibles: ENCOLADA → ENVIANDO → ENTREGADA | PENDIENTE_REINTENTO (1, 2, 5, 10, 30 min) → FALLIDA.
 */
@Service
public class DespachadorNotificacionesService {
    private static final Logger log = LoggerFactory.getLogger(DespachadorNotificacionesService.class);
    private final JdbcTemplate jdbc;
    private final SelectorMensajeria selector;
    private final Parametros parametros;
    private final EstadoFuentes fuentes;
    private final ExecutorService hilos;
    private final int paralelos;
    private final double relojFactor;

    public DespachadorNotificacionesService(JdbcTemplate jdbc, SelectorMensajeria selector, Parametros parametros, EstadoFuentes fuentes,
                                            @Value("${higiepro.envios-paralelos}") int paralelos,
                                            @Value("${higiepro.reloj.factor:1}") double relojFactor) {
        this.jdbc = jdbc;
        this.selector = selector;
        this.parametros = parametros;
        this.fuentes = fuentes;
        this.paralelos = paralelos;
        this.relojFactor = Math.max(1.0, relojFactor);
        this.hilos = Executors.newFixedThreadPool(paralelos);
    }

    @Scheduled(initialDelay = 4000, fixedDelay = 1000)
    public void despachar() {
        // Recupera envíos interrumpidos (p. ej. el worker se detuvo a mitad de un envío).
        jdbc.update("UPDATE notificaciones.notificacion SET estado = 'PENDIENTE_REINTENTO', ultimo_error = 'Envío interrumpido; se reintenta', actualizada_en = clock_timestamp() "
                + "WHERE estado = 'ENVIANDO' AND actualizada_en < clock_timestamp() - interval '60 seconds'");
        List<Map<String, Object>> lote = jdbc.queryForList("""
                UPDATE notificaciones.notificacion SET estado = 'ENVIANDO', actualizada_en = clock_timestamp()
                WHERE id IN (SELECT id FROM notificaciones.notificacion
                             WHERE estado IN ('ENCOLADA','PENDIENTE_REINTENTO') AND proximo_intento_en <= clock_timestamp()
                             ORDER BY prioridad, proximo_intento_en LIMIT ? FOR UPDATE SKIP LOCKED)
                RETURNING id, evento_id, destinatario, asunto, cuerpo, referencia, intentos""", paralelos);
        if (lote.isEmpty()) return;
        PuertoMensajeria proveedor = selector.activo();
        List<Callable<Boolean>> tareas = new ArrayList<>();
        for (Map<String, Object> n : lote) tareas.add(() -> enviarUna(proveedor, n));
        try {
            List<java.util.concurrent.Future<Boolean>> resultados = hilos.invokeAll(tareas, 30, TimeUnit.SECONDS);
            long ok = resultados.stream().filter(f -> {
                try {
                    return f.isDone() && !f.isCancelled() && Boolean.TRUE.equals(f.get());
                } catch (Exception e) {
                    return false;
                }
            }).count();
            if (ok > 0) fuentes.ok("MENSAJERIA", proveedor.nombre() + ": " + ok + " entregada(s) en el último lote");
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
    }

    private boolean enviarUna(PuertoMensajeria proveedor, Map<String, Object> n) {
        long id = ((Number) n.get("id")).longValue();
        int intento = ((Number) n.get("intentos")).intValue() + 1;
        String destinatario = String.valueOf(n.get("destinatario"));
        long t0 = System.nanoTime();
        try {
            PuertoMensajeria.ResultadoEnvio r = proveedor.enviar(new PuertoMensajeria.Mensaje("notif-" + id, destinatario, String.valueOf(n.get("asunto")),
                    String.valueOf(n.get("cuerpo")), (String) n.get("referencia"), String.valueOf(n.get("evento_id"))));
            int ms = (int) ((System.nanoTime() - t0) / 1_000_000);
            jdbc.update("UPDATE notificaciones.notificacion SET estado = 'ENTREGADA', intentos = ?, proveedor = ?, id_mensaje_proveedor = ?, entregada_en = clock_timestamp(), "
                    + "ultimo_error = NULL, actualizada_en = clock_timestamp() WHERE id = ?", intento, proveedor.nombre(), r.idMensajeProveedor(), id);
            bitacora(id, intento, proveedor.nombre(), "ENTREGADA", "id proveedor " + r.idMensajeProveedor(), ms, destinatario);
            return true;
        } catch (Exception e) {
            int ms = (int) ((System.nanoTime() - t0) / 1_000_000);
            String motivo = e instanceof ConnectException ? "Proveedor no disponible (conexión rechazada)"
                    : e instanceof HttpTimeoutException ? "Proveedor lento: sin respuesta en 2 s" : e.getMessage();
            if (intento >= parametros.maximoIntentos()) {
                jdbc.update("UPDATE notificaciones.notificacion SET estado = 'FALLIDA', intentos = ?, proveedor = ?, ultimo_error = ?, actualizada_en = clock_timestamp() WHERE id = ?",
                        intento, proveedor.nombre(), recortar(motivo), id);
                bitacora(id, intento, proveedor.nombre(), "FALLIDA", motivo + " — se agotaron los reintentos", ms, destinatario);
            } else {
                List<Integer> cal = parametros.calendarioMinutos();
                int minutos = cal.get(Math.min(intento, cal.size()) - 1);
                Duration espera = Duration.ofSeconds(Math.max(1, Math.round(minutos * 60 / relojFactor)));
                jdbc.update("UPDATE notificaciones.notificacion SET estado = 'PENDIENTE_REINTENTO', intentos = ?, proveedor = ?, ultimo_error = ?, "
                                + "proximo_intento_en = clock_timestamp() + make_interval(secs => ?), actualizada_en = clock_timestamp() WHERE id = ?",
                        intento, proveedor.nombre(), recortar(motivo), (double) espera.toSeconds(), id);
                bitacora(id, intento, proveedor.nombre(), "ERROR", motivo + " — próximo intento en " + espera.toSeconds() + " s", ms, destinatario);
            }
            fuentes.falla("MENSAJERIA", e instanceof HttpTimeoutException ? "DEGRADADO" : "NO_DISPONIBLE", proveedor.nombre() + ": " + motivo);
            log.info("Notificación {} intento {} falló: {}", id, intento, motivo);
            return false;
        }
    }

    private void bitacora(long id, int intento, String proveedor, String resultado, String detalle, int ms, String destinatario) {
        jdbc.update("INSERT INTO notificaciones.bitacora_envio (notificacion_id, intento, proveedor, resultado, detalle, duracion_ms, destinatario) VALUES (?,?,?,?,?,?,?)",
                id, intento, proveedor, resultado, recortar(detalle), ms, destinatario);
    }

    private static String recortar(String s) {
        return s == null ? null : (s.length() > 300 ? s.substring(0, 300) : s);
    }
}
