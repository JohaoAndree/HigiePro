package com.higiepro;

import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.cache.annotation.EnableCaching;
import org.springframework.scheduling.annotation.EnableScheduling;

/**
 * Monolito modular HigiePro: M1 CRM (clientes), M2 Pedidos, M3 Atención, M4 E-commerce,
 * M5 Notificaciones/Dashboard y los componentes transversales Seguridad e Integración (7.1, 7.2).
 */
@SpringBootApplication
@EnableScheduling
@EnableCaching
public class HigieProBackendApplication {
    public static void main(String[] args) {
        SpringApplication.run(HigieProBackendApplication.class, args);
    }
}
