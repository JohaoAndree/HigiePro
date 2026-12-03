package com.higiepro.pedidos.api;

import java.time.OffsetDateTime;
import java.util.Collection;
import java.util.Map;

/** Disponibilidad real = stock físico sincronizado − reservas activas (RF2.4, RF4.5). Sin caché. */
public interface ConsultaDisponibilidad {

    Map<String, Disponibilidad> consultar(Collection<String> skus, String sede);

    record Disponibilidad(String sku, String sede, int fisico, int reservado, int disponible,
                          OffsetDateTime sincronizadoEn, String fuente) {
        public String indicador() {
            if (disponible <= 0) return "AGOTADO";
            if (disponible <= 5) return "POCAS_UNIDADES";
            return "DISPONIBLE";
        }

        public static Disponibilidad sinStock(String sku, String sede) {
            return new Disponibilidad(sku, sede, 0, 0, 0, null, null);
        }
    }
}
