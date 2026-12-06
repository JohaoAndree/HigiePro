package com.higiepro;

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

import java.util.List;
import java.util.Map;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.jupiter.api.Assertions.assertEquals;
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
}
