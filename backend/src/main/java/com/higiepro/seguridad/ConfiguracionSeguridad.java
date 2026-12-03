package com.higiepro.seguridad;

import com.fasterxml.jackson.databind.ObjectMapper;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.http.HttpMethod;
import org.springframework.http.MediaType;
import org.springframework.security.config.annotation.method.configuration.EnableMethodSecurity;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.http.SessionCreationPolicy;
import org.springframework.security.oauth2.jwt.JwtDecoder;
import org.springframework.security.oauth2.jwt.JwtValidators;
import org.springframework.security.oauth2.jwt.NimbusJwtDecoder;
import org.springframework.security.web.AuthenticationEntryPoint;
import org.springframework.security.web.SecurityFilterChain;
import org.springframework.security.web.access.AccessDeniedHandler;

import java.io.IOException;
import java.time.OffsetDateTime;
import java.util.LinkedHashMap;
import java.util.Map;

/**
 * T-SEG-01/02: autenticación con tokens JWT RS256 emitidos por Keycloak (realm higiepro) y
 * autorización RBAC verificada SIEMPRE en el backend (@PreAuthorize en cada controlador).
 * Sin sesión en memoria (stateless): cualquier réplica atiende cualquier solicitud (T-ECO-01).
 */
@Configuration
@EnableMethodSecurity
public class ConfiguracionSeguridad {

    @Bean
    SecurityFilterChain cadenaSeguridad(HttpSecurity http, BitacoraAcceso bitacora, ObjectMapper om) throws Exception {
        AuthenticationEntryPoint noAutenticado = (req, res, ex) -> {
            bitacora.registrar(req, 401, "Token ausente o inválido: " + ex.getMessage());
            escribir(om, req, res, 401, "NO_AUTENTICADO", "Se requiere un token válido emitido por el proveedor de identidad.");
        };
        AccessDeniedHandler denegado = (req, res, ex) -> {
            bitacora.registrar(req, 403, ex.getMessage());
            escribir(om, req, res, 403, "ACCESO_DENEGADO", "Su rol no permite esta operación.");
        };
        http.csrf(c -> c.disable())
            .sessionManagement(s -> s.sessionCreationPolicy(SessionCreationPolicy.STATELESS))
            .authorizeHttpRequests(a -> a
                .requestMatchers("/actuator/health", "/actuator/health/**", "/api/info", "/error").permitAll()
                .requestMatchers(HttpMethod.GET, "/api/tienda/catalogo", "/api/tienda/categorias", "/api/tienda/productos/**").permitAll()
                .requestMatchers(HttpMethod.GET, "/api/tienda/libro-reclamaciones/motivos").permitAll()
                .requestMatchers(HttpMethod.POST, "/api/tienda/libro-reclamaciones").permitAll()
                .requestMatchers(HttpMethod.POST, "/api/pagos/callback").permitAll()
                .anyRequest().authenticated())
            .oauth2ResourceServer(o -> o
                .jwt(j -> j.jwtAuthenticationConverter(new ConvertidorRoles()))
                .authenticationEntryPoint(noAutenticado))
            .exceptionHandling(e -> e.authenticationEntryPoint(noAutenticado).accessDeniedHandler(denegado));
        return http.build();
    }

    /** Firma validada con el JWKS interno de Keycloak; emisor validado contra la URL pública HTTPS. */
    @Bean
    JwtDecoder jwtDecoder(@Value("${spring.security.oauth2.resourceserver.jwt.jwk-set-uri}") String jwks,
                          @Value("${higiepro.jwt-issuer}") String emisor) {
        NimbusJwtDecoder decoder = NimbusJwtDecoder.withJwkSetUri(jwks).build();
        decoder.setJwtValidator(JwtValidators.createDefaultWithIssuer(emisor));
        return decoder;
    }

    static void escribir(ObjectMapper om, HttpServletRequest req, HttpServletResponse res, int status,
                         String codigo, String mensaje) throws IOException {
        if (res.isCommitted()) return;
        Map<String, Object> cuerpo = new LinkedHashMap<>();
        cuerpo.put("codigo", codigo);
        cuerpo.put("mensaje", mensaje);
        cuerpo.put("ruta", req.getRequestURI());
        cuerpo.put("fecha", OffsetDateTime.now().toString());
        res.setStatus(status);
        res.setContentType(MediaType.APPLICATION_JSON_VALUE);
        res.setCharacterEncoding("UTF-8");
        om.writeValue(res.getOutputStream(), cuerpo);
    }
}
