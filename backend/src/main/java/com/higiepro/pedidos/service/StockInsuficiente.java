package com.higiepro.pedidos.service;

import java.time.OffsetDateTime;
import java.util.List;
import java.util.Map;

/** Señal interna para revertir la transacción completa cuando alguna línea no alcanza (RF2.5, ESCC-09). */
public class StockInsuficiente extends RuntimeException {
    private final List<Map<String, Object>> faltantes;
    private final OffsetDateTime detectadoEn;

    public StockInsuficiente(List<Map<String, Object>> faltantes, OffsetDateTime detectadoEn) {
        super("Disponibilidad insuficiente en " + faltantes.size() + " línea(s)");
        this.faltantes = faltantes;
        this.detectadoEn = detectadoEn;
    }

    public List<Map<String, Object>> faltantes() { return faltantes; }
    public OffsetDateTime detectadoEn() { return detectadoEn; }
}
