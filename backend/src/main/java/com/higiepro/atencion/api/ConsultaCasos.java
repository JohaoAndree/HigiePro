package com.higiepro.atencion.api;

import java.time.OffsetDateTime;
import java.util.List;

/** Lectura de casos para la conciliación de indicadores del Dashboard (M5). */
public interface ConsultaCasos {

    List<CasoRegistrado> casosRegistrados(OffsetDateTime desde, OffsetDateTime hasta);

    record CasoRegistrado(long id, String codigo, String tipo, String estado, String motivo, OffsetDateTime fechaRegistro) {}
}
