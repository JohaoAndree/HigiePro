package com.higiepro.worker;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.higiepro.worker.comun.EstadoFuentes;
import com.higiepro.worker.consumidores.ConsumidorNotificaciones;
import com.higiepro.worker.outbox.ConsumidorEventos;
import com.higiepro.worker.outbox.Evento;
import com.higiepro.worker.outbox.OutboxPollerService;
import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.RowMapper;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.SimpleTransactionStatus;

import java.time.OffsetDateTime;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.contains;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.mockingDetails;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

/** Pruebas unitarias puras (sin BD ni Docker) para outbox, payload E3 y despachador del worker. */
class WorkerLogicaTest {

    private final ObjectMapper om = new ObjectMapper();

    @Test
    @SuppressWarnings("unchecked")
    void outboxPollerAceptaVersion1YMarcaProcesado() throws Exception {
        JdbcTemplate jdbc = mock(JdbcTemplate.class);
        EstadoFuentes fuentes = mock(EstadoFuentes.class);
        PlatformTransactionManager tm = mock(PlatformTransactionManager.class);
        when(tm.getTransaction(any())).thenReturn(new SimpleTransactionStatus());

        ConsumidorEventos consumidor = mock(ConsumidorEventos.class);
        when(consumidor.nombre()).thenReturn("notificaciones");
        when(consumidor.interesa("PedidoConfirmado")).thenReturn(true);

        UUID id = UUID.randomUUID();
        Evento evento = new Evento("pedidos", id, "PedidoConfirmado", 1, "100",
                om.readTree("{\"codigo\":\"PED-2026-000100\",\"correo\":\"cli@higiepro.local\"}"),
                OffsetDateTime.now(), 0);

        when(jdbc.query(contains("pedidos.outbox_evento WHERE estado = 'PENDIENTE'"), any(RowMapper.class)))
                .thenReturn(List.of(evento));
        when(jdbc.update(contains("consumidor_evento_procesado"), eq(id), eq("notificaciones")))
                .thenReturn(1);

        OutboxPollerService poller = new OutboxPollerService(jdbc, om, List.of(consumidor), fuentes, tm, 7);
        poller.sondear();

        verify(consumidor).procesar(evento);
        verify(jdbc).update(contains("SET estado = 'PROCESADO'"), eq(id));
    }

    @Test
    @SuppressWarnings("unchecked")
    void outboxPollerRechazaVersionDesconocidaSinMarcarProcesado() throws Exception {
        JdbcTemplate jdbc = mock(JdbcTemplate.class);
        EstadoFuentes fuentes = mock(EstadoFuentes.class);
        PlatformTransactionManager tm = mock(PlatformTransactionManager.class);

        ConsumidorEventos consumidor = mock(ConsumidorEventos.class);
        when(consumidor.interesa(any())).thenReturn(true);

        UUID id = UUID.randomUUID();
        Evento evento = new Evento("pedidos", id, "PedidoConfirmado", 2, "101",
                om.readTree("{\"codigo\":\"PED-2026-000101\"}"),
                OffsetDateTime.now(), 0);

        when(jdbc.query(contains("pedidos.outbox_evento WHERE estado = 'PENDIENTE'"), any(RowMapper.class)))
                .thenReturn(List.of(evento));

        OutboxPollerService poller = new OutboxPollerService(jdbc, om, List.of(consumidor), fuentes, tm, 7);
        poller.sondear();

        verify(consumidor, never()).procesar(any());
        verify(jdbc, never()).update(contains("SET estado = 'PROCESADO'"), any(Object.class));
        verify(jdbc).update(contains("SET intentos = intentos + 1, ultimo_error = ?"),
                contains("Versión de payload no soportada: 2"), eq(id));
    }

    @Test
    void consumidorNotificacionesExtraeCorreoYNombreDelEventoSinConsultarCrm() throws Exception {
        JdbcTemplate jdbc = mock(JdbcTemplate.class);
        ConsumidorNotificaciones consumidor = new ConsumidorNotificaciones(jdbc);

        UUID id = UUID.randomUUID();
        OffsetDateTime ahora = OffsetDateTime.now();
        Evento evento = new Evento("pedidos", id, "PedidoConfirmado", 1, "100",
                om.readTree("""
                        {
                          "clienteId": 1,
                          "correo": "cliente@higiepro.local",
                          "clienteNombre": "Clínica Vida Plena",
                          "codigo": "PED-2026-000100",
                          "total": "120.00"
                        }
                        """),
                ahora, 0);

        when(jdbc.queryForList(contains("plantilla_notificacion"), eq("PedidoConfirmado")))
                .thenReturn(List.of(Map.of("asunto", "Pedido {{codigo}}", "cuerpo", "Hola {{cliente}}")));

        consumidor.procesar(evento);

        verify(jdbc).update(
                contains("INSERT INTO notificaciones.notificacion"),
                eq(id), eq("PedidoConfirmado"), eq(1L), eq("cliente@higiepro.local"),
                eq("Pedido PED-2026-000100"), eq("Hola Clínica Vida Plena"), eq("PED-2026-000100"), eq(ahora));

        boolean consultoCrm = mockingDetails(jdbc).getInvocations().stream()
                .anyMatch(inv -> inv.getArguments().length > 0 && String.valueOf(inv.getArguments()[0]).contains("crm.cliente"));
        assertTrue(!consultoCrm);
    }

    @Test
    void consumidorNotificacionesOmiteEventoSinCorreo() throws Exception {
        JdbcTemplate jdbc = mock(JdbcTemplate.class);
        ConsumidorNotificaciones consumidor = new ConsumidorNotificaciones(jdbc);

        Evento evento = new Evento("atencion", UUID.randomUUID(), "CasoRegistrado", 1, "55",
                om.readTree("{\"clienteId\": 0, \"codigoCaso\": \"REC-2026-000055\"}"),
                OffsetDateTime.now(), 0);

        consumidor.procesar(evento);

        verifyNoInteractions(jdbc);
    }
}
