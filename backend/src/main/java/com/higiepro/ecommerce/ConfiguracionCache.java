package com.higiepro.ecommerce;

import com.github.benmanes.caffeine.cache.Caffeine;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.cache.CacheManager;
import org.springframework.cache.caffeine.CaffeineCacheManager;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

import java.time.Duration;

/** Cache-Aside del catálogo web en memoria de cada réplica (T-ECO-03, 8.4 P-ECO-05): vence a los CATALOGO_TTL_S segundos. */
@Configuration
public class ConfiguracionCache {
    @Bean
    CacheManager cacheManager(@Value("${higiepro.catalogo-ttl-segundos}") long ttl) {
        CaffeineCacheManager m = new CaffeineCacheManager("catalogo", "categorias");
        m.setCaffeine(Caffeine.newBuilder().expireAfterWrite(Duration.ofSeconds(ttl)).maximumSize(2000).recordStats());
        return m;
    }
}
