package com.higiepro;

import com.higiepro.atencion.domain.CasoAtencion;
import com.higiepro.atencion.domain.EstadoCaso;
import com.higiepro.pedidos.domain.EstadoPedido;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** Reglas de dominio sin base de datos: flujo de estados (RF2.9, RF3.6) e invariante de cierre (ESC-ATC-06). */
class ReglasDominioTest {

    @Test
    void flujoDePedidoRespetaLaMaquinaDeEstados() {
        assertTrue(EstadoPedido.PENDIENTE.puedePasarA(EstadoPedido.CONFIRMADO));
        assertTrue(EstadoPedido.PENDIENTE_PAGO.puedePasarA(EstadoPedido.CANCELADO));
        assertTrue(EstadoPedido.CONFIRMADO.puedePasarA(EstadoPedido.EN_PREPARACION));
        assertFalse(EstadoPedido.PENDIENTE.puedePasarA(EstadoPedido.DESPACHADO));
        assertFalse(EstadoPedido.ENTREGADO.puedePasarA(EstadoPedido.CANCELADO));
        assertFalse(EstadoPedido.EN_PREPARACION.puedePasarA(EstadoPedido.CANCELADO));
        assertTrue(EstadoPedido.CONFIRMADO.conReservaActiva());
        assertFalse(EstadoPedido.DESPACHADO.conReservaActiva());
    }

    @Test
    void flujoDeCasoRespetaLaMaquinaDeEstados() {
        assertTrue(EstadoCaso.REGISTRADO.puedePasarA(EstadoCaso.EN_EVALUACION));
        assertTrue(EstadoCaso.CON_RESPUESTA.puedePasarA(EstadoCaso.EN_EVALUACION));
        assertFalse(EstadoCaso.REGISTRADO.puedePasarA(EstadoCaso.CERRADO));
        assertFalse(EstadoCaso.CERRADO.puedePasarA(EstadoCaso.EN_EVALUACION));
    }

    @Test
    void noSeCierraUnCasoSinRespuesta() {
        CasoAtencion c = new CasoAtencion(1L, "REC-2026-000001", "RECLAMO", 1L, "Cliente", null, null, "WEB", "M", "Motivo", "Detalle", "ALTA", "u");
        IllegalStateException e = assertThrows(IllegalStateException.class, () -> c.cerrar("supervisor", "Resuelto", 0));
        assertEquals("SIN_RESPUESTA", e.getMessage());
        assertEquals(EstadoCaso.REGISTRADO, c.getEstado());
    }

    @Test
    void cierreValidoDesdeConRespuesta() {
        CasoAtencion c = new CasoAtencion(1L, "REC-2026-000001", "RECLAMO", 1L, "Cliente", null, null, "WEB", "M", "Motivo", "Detalle", "ALTA", "u");
        c.pasarA(EstadoCaso.EN_EVALUACION);
        c.pasarA(EstadoCaso.CON_RESPUESTA);
        c.cerrar("supervisor", "Resuelto", 1);
        assertEquals(EstadoCaso.CERRADO, c.getEstado());
        assertEquals("supervisor", c.getCerradoPor());
    }
}
