package com.higiepro.atencion.domain;

import java.util.EnumMap;
import java.util.EnumSet;
import java.util.Map;
import java.util.Set;

/** Flujo de estados del caso (4.3 D2 y 6.4 §3). */
public enum EstadoCaso {
    REGISTRADO, EN_EVALUACION, CON_RESPUESTA, CERRADO;

    private static final Map<EstadoCaso, Set<EstadoCaso>> TRANSICIONES = new EnumMap<>(EstadoCaso.class);

    static {
        TRANSICIONES.put(REGISTRADO, EnumSet.of(EN_EVALUACION));
        TRANSICIONES.put(EN_EVALUACION, EnumSet.of(CON_RESPUESTA));
        TRANSICIONES.put(CON_RESPUESTA, EnumSet.of(EN_EVALUACION, CERRADO));
        TRANSICIONES.put(CERRADO, EnumSet.noneOf(EstadoCaso.class));
    }

    public boolean puedePasarA(EstadoCaso destino) {
        return TRANSICIONES.get(this).contains(destino);
    }

    public Set<EstadoCaso> siguientes() {
        return TRANSICIONES.get(this);
    }
}
