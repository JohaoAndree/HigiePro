package com.higiepro.comun;

import java.util.List;

/** Resultado paginado (paginación obligatoria, 4.1 D4 y 4.3 D4). */
public record Pagina<T>(List<T> items, int pagina, int tamano, long total) {
    public static int tamanoSeguro(Integer tamano, int porDefecto) {
        if (tamano == null || tamano <= 0) return porDefecto;
        return Math.min(tamano, 100);
    }

    public static int paginaSegura(Integer pagina) {
        return pagina == null || pagina < 0 ? 0 : pagina;
    }
}
