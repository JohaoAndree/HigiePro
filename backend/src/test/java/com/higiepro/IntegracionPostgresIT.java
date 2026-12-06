package com.higiepro;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.higiepro.atencion.service.GestionCasosService;
import com.higiepro.clientes.service.GestionClientesService;
import com.higiepro.pedidos.api.GestionPedidos;
import com.higiepro.pedidos.service.ReservaStockService;
import com.higiepro.pedidos.service.VerificadorInventario;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.oauth2.jwt.JwtDecoder;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.testcontainers.containers.PostgreSQLContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;

import java.math.BigDecimal;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.anyList;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.when;

/** Pruebas de integración reales contra PostgreSQL 16 (Flyway V1–V9) mediante Testcontainers. */
@Testcontainers
@SpringBootTest
class IntegracionPostgresIT {

    @Container
    static final PostgreSQLContainer<?> POSTGRES = new PostgreSQLContainer<>("postgres:16-alpine")
            .withDatabaseName("higiepro")
            .withUsername("higiepro")
            .withPassword("higiepro_test");

    @DynamicPropertySource
    static void datasourceProps(DynamicPropertyRegistry r) {
        r.add("spring.datasource.url", POSTGRES::getJdbcUrl);
        r.add("spring.datasource.username", POSTGRES::getUsername);
        r.add("spring.datasource.password", POSTGRES::getPassword);
    }

    @MockitoBean
    private JwtDecoder jwtDecoder;

    @MockitoBean
    private VerificadorInventario verificadorInventario;

    @Autowired
    private ReservaStockService reservaStockService;

    @Autowired
    private GestionPedidos gestionPedidos;

    @Autowired
    private GestionClientesService gestionClientesService;

    @Autowired
    private GestionCasosService gestionCasosService;

    @Autowired
    private JdbcTemplate jdbc;

    @Autowired
    private ObjectMapper objectMapper;

    @BeforeEach
    void prepararMocks() {
        when(verificadorInventario.verificar(anyList(), anyString()))
                .thenReturn(new VerificadorInventario.Verificacion(true, "TEST", 1L, null, List.of()));
    }

    @Test
    void concurrenciaStockSinSobreventaEscc09() throws InterruptedException {
        jdbc.update("""
                INSERT INTO pedidos.stock_producto (sku, sede, fisico, reservado, fisico_reportado, sincronizado_en, fuente)
                VALUES ('IT-STOCK-001', 'LIMA', 3, 0, 3, clock_timestamp(), 'TEST')
                ON CONFLICT (sku, sede) DO UPDATE SET fisico = 3, reservado = 0
                """);

        int hilos = 10;
        ExecutorService pool = Executors.newFixedThreadPool(hilos);
        CountDownLatch listos = new CountDownLatch(hilos);
        CountDownLatch inicio = new CountDownLatch(1);
        CountDownLatch fin = new CountDownLatch(hilos);
        AtomicInteger exitosos = new AtomicInteger();
        AtomicInteger rechazados = new AtomicInteger();

        for (int i = 0; i < hilos; i++) {
            pool.submit(() -> {
                listos.countDown();
                try {
                    inicio.await();
                    if (reservaStockService.reservar("IT-STOCK-001", "LIMA", 1)) {
                        exitosos.incrementAndGet();
                    } else {
                        rechazados.incrementAndGet();
                    }
                } catch (InterruptedException e) {
                    Thread.currentThread().interrupt();
                } finally {
                    fin.countDown();
                }
            });
        }

        assertTrue(listos.await(10, TimeUnit.SECONDS));
        inicio.countDown();
        assertTrue(fin.await(15, TimeUnit.SECONDS));
        pool.shutdownNow();

        assertEquals(3, exitosos.get());
        assertEquals(7, rechazados.get());

        Map<String, Object> fila = jdbc.queryForMap(
                "SELECT fisico, reservado FROM pedidos.stock_producto WHERE sku = 'IT-STOCK-001' AND sede = 'LIMA'");
        int fisico = ((Number) fila.get("fisico")).intValue();
        int reservado = ((Number) fila.get("reservado")).intValue();
        assertEquals(3, fisico);
        assertEquals(3, reservado);
        assertTrue(reservado <= fisico);
        assertEquals(0, fisico - reservado);
    }

    @Test
    void idempotenciaPedidoWebSinDuplicadosEscc10() {
        BigDecimal precioVigente = jdbc.queryForObject(
                "SELECT precio_vigente FROM integracion.catalogo_maestro WHERE sku = 'HIG-JAB-001'", BigDecimal.class);
        jdbc.update("UPDATE pedidos.stock_producto SET fisico = GREATEST(fisico, reservado + 10) WHERE sku = 'HIG-JAB-001' AND sede = 'LIMA'");
        Map<String, Object> cli = jdbc.queryForMap(
                "SELECT razon_social, correo, tipo_cliente FROM crm.cliente WHERE id = 6");

        String clave = "it-idem-" + UUID.randomUUID();
        GestionPedidos.SolicitudPedidoWeb solicitud = new GestionPedidos.SolicitudPedidoWeb(
                clave, 6L, (String) cli.get("razon_social"), (String) cli.get("correo"),
                (String) cli.get("tipo_cliente"), "LIMA",
                List.of(new GestionPedidos.LineaSolicitada("HIG-JAB-001", 1, precioVigente)),
                "cliente-6");

        GestionPedidos.ResultadoPedidoWeb r1 = gestionPedidos.crearPedidoWeb(solicitud);
        GestionPedidos.ResultadoPedidoWeb r2 = gestionPedidos.crearPedidoWeb(solicitud);

        assertFalse(r1.repetido());
        assertTrue(r2.repetido());
        assertEquals(r1.pedido().id(), r2.pedido().id());
        assertEquals(2, r2.usosClave());
        Integer totalPedidos = jdbc.queryForObject(
                "SELECT count(*) FROM pedidos.pedido WHERE clave_operacion = ?", Integer.class, clave);
        assertEquals(1, totalPedidos);
    }

    @Test
    void outboxPorEsquemaYPayloadE3() throws Exception {
        Map<String, Object> clienteCreado = gestionClientesService.registrar(new GestionClientesService.SolicitudCliente(
                "B2C", "DNI", "76543210", "Cliente IT Outbox", null,
                "+51 999888777", "it.outbox@ejemplo.local", "Av. Test 123", "LIMA", true, null));

        Map<String, Object> outboxCrm = jdbc.queryForMap(
                "SELECT tipo_evento, version_payload, estado, payload::text AS payload FROM crm.outbox_evento "
                        + "WHERE agregado_id = ? AND tipo_evento = 'ClienteRegistrado'",
                String.valueOf(clienteCreado.get("id")));
        assertEquals("ClienteRegistrado", outboxCrm.get("tipo_evento"));
        assertEquals(1, ((Number) outboxCrm.get("version_payload")).intValue());
        assertEquals("PENDIENTE", outboxCrm.get("estado"));
        JsonNode jsonCrm = objectMapper.readTree((String) outboxCrm.get("payload"));
        assertEquals("it.outbox@ejemplo.local", jsonCrm.path("correo").asText());

        Map<String, Object> casoCreado = gestionCasosService.registrarReclamoPublico(
                new GestionCasosService.SolicitudLibroPublico(null, "Visitante IT", "visitante.it@ejemplo.local",
                        "RECLAMO", null, "ATENCION_INADECUADA", "Prueba de outbox E1/E3", "Respuesta formal", null));

        Map<String, Object> outboxAtencion = jdbc.queryForMap(
                "SELECT tipo_evento, version_payload, estado, payload::text AS payload FROM atencion.outbox_evento "
                        + "WHERE agregado_id = ? AND tipo_evento = 'CasoRegistrado'",
                String.valueOf(casoCreado.get("id")));
        assertEquals("CasoRegistrado", outboxAtencion.get("tipo_evento"));
        assertEquals(1, ((Number) outboxAtencion.get("version_payload")).intValue());
        assertEquals("PENDIENTE", outboxAtencion.get("estado"));
        JsonNode jsonAtencion = objectMapper.readTree((String) outboxAtencion.get("payload"));
        assertEquals("visitante.it@ejemplo.local", jsonAtencion.path("correo").asText());
    }
}
