package com.higiepro.seguridad;

import org.springframework.security.core.Authentication;
import org.springframework.security.core.GrantedAuthority;
import org.springframework.security.core.context.SecurityContextHolder;

import java.util.Set;
import java.util.TreeSet;

/** Acceso al usuario autenticado (claim preferred_username del token de Keycloak). */
public final class UsuarioActual {
    private UsuarioActual() {}

    public static String nombre() {
        Authentication a = SecurityContextHolder.getContext().getAuthentication();
        if (a == null || !a.isAuthenticated() || "anonymousUser".equals(a.getName())) return "anonimo";
        return a.getName();
    }

    public static Set<String> roles() {
        Set<String> r = new TreeSet<>();
        Authentication a = SecurityContextHolder.getContext().getAuthentication();
        if (a != null) {
            for (GrantedAuthority g : a.getAuthorities()) {
                String s = g.getAuthority();
                if (s.startsWith("ROLE_")) r.add(s.substring(5));
            }
        }
        return r;
    }

    public static boolean tiene(String rol) {
        return roles().contains(rol);
    }

    public static boolean tieneAlguno(String... roles) {
        Set<String> propios = roles();
        for (String r : roles) if (propios.contains(r)) return true;
        return false;
    }
}
