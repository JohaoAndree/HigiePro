package com.higiepro.seguridad;

import org.springframework.core.convert.converter.Converter;
import org.springframework.security.authentication.AbstractAuthenticationToken;
import org.springframework.security.core.GrantedAuthority;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationToken;

import java.util.ArrayList;
import java.util.Collection;
import java.util.List;
import java.util.Map;

/** Convierte los roles del realm de Keycloak (realm_access.roles) en autoridades ROLE_* (RBAC, T-SEG-02). */
public class ConvertidorRoles implements Converter<Jwt, AbstractAuthenticationToken> {
    @Override
    public AbstractAuthenticationToken convert(Jwt jwt) {
        List<GrantedAuthority> autoridades = new ArrayList<>();
        Map<String, Object> realm = jwt.getClaimAsMap("realm_access");
        if (realm != null && realm.get("roles") instanceof Collection<?> roles) {
            for (Object r : roles) {
                String rol = String.valueOf(r);
                if (rol.equals(rol.toUpperCase())) {
                    autoridades.add(new SimpleGrantedAuthority("ROLE_" + rol));
                }
            }
        }
        String nombre = jwt.getClaimAsString("preferred_username");
        if (nombre == null) nombre = jwt.getSubject();
        return new JwtAuthenticationToken(jwt, autoridades, nombre);
    }
}
