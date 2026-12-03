package com.higiepro.pedidos.domain;

import java.util.EnumMap;
import java.util.EnumSet;
import java.util.Map;
import java.util.Set;

/** Flujo de estados del pedido (4.2 Decisión 2 y 6.4 §2). Las transiciones no permitidas se rechazan en el dominio. */
public enum EstadoPedido {
    PENDIENTE, PENDIENTE_PAGO, PENDIENTE_VERIFICACION, CONFIRMADO, EN_PREPARACION, DESPACHADO, ENTREGADO, CANCELADO;

    private static final Map<EstadoPedido, Set<EstadoPedido>> TRANSICIONES = new EnumMap<>(EstadoPedido.class);

    static {
        TRANSICIONES.put(PENDIENTE, EnumSet.of(PENDIENTE_PAGO, PENDIENTE_VERIFICACION, CONFIRMADO, CANCELADO));
        TRANSICIONES.put(PENDIENTE_PAGO, EnumSet.of(CONFIRMADO, PENDIENTE_VERIFICACION, CANCELADO));
        TRANSICIONES.put(PENDIENTE_VERIFICACION, EnumSet.of(CONFIRMADO, CANCELADO));
        TRANSICIONES.put(CONFIRMADO, EnumSet.of(EN_PREPARACION, CANCELADO));
        TRANSICIONES.put(EN_PREPARACION, EnumSet.of(DESPACHADO));
        TRANSICIONES.put(DESPACHADO, EnumSet.of(ENTREGADO));
        TRANSICIONES.put(ENTREGADO, EnumSet.noneOf(EstadoPedido.class));
        TRANSICIONES.put(CANCELADO, EnumSet.noneOf(EstadoPedido.class));
    }

    public boolean puedePasarA(EstadoPedido destino) {
        return TRANSICIONES.get(this).contains(destino);
    }

    public Set<EstadoPedido> siguientes() {
        return TRANSICIONES.get(this);
    }

    /** Estados en los que el pedido mantiene unidades reservadas. */
    public boolean conReservaActiva() {
        return this == PENDIENTE_PAGO || this == PENDIENTE_VERIFICACION || this == CONFIRMADO || this == EN_PREPARACION;
    }

    /** Estados que cuentan como venta confirmada (o en curso tras la confirmación). */
    public boolean confirmadoOPosterior() {
        return this == CONFIRMADO || this == EN_PREPARACION || this == DESPACHADO || this == ENTREGADO;
    }
}
