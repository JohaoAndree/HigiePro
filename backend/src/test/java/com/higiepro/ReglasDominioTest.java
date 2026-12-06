package com.higiepro;

import com.higiepro.atencion.domain.CasoAtencion;
import com.higiepro.atencion.domain.EstadoCaso;
import com.higiepro.atencion.domain.ReclamoLibro;
import com.higiepro.clientes.service.GestionClientesService;
import com.higiepro.comun.ErrorNegocio;
import com.higiepro.pedidos.domain.EstadoPedido;
import jakarta.persistence.Version;
import org.junit.jupiter.api.Test;

import java.lang.reflect.Field;
import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Method;
import java.math.BigDecimal;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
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

    private static void validarDoc(String tipoCliente, String tipoDoc, String numero) {
        try {
            Method m = GestionClientesService.class.getDeclaredMethod("validarDocumento", String.class, String.class, String.class);
            m.setAccessible(true);
            m.invoke(null, tipoCliente, tipoDoc, numero);
        } catch (InvocationTargetException ex) {
            if (ex.getCause() instanceof RuntimeException re) throw re;
            throw new RuntimeException(ex.getCause());
        } catch (ReflectiveOperationException ex) {
            throw new RuntimeException(ex);
        }
    }

    @Test
    void rucValidoDe11DigitosConPrefijoPermitidoAceptado() {
        assertDoesNotThrow(() -> validarDoc("B2B", "RUC", "20123456789"));
        assertDoesNotThrow(() -> validarDoc("B2B", "RUC", "10123456789"));
        assertDoesNotThrow(() -> validarDoc("B2B", "RUC", "15123456789"));
        assertDoesNotThrow(() -> validarDoc("B2B", "RUC", "17123456789"));
    }

    @Test
    void rucInvalidoRechazadoConDocumentoInvalido() {
        ErrorNegocio corto = assertThrows(ErrorNegocio.class, () -> validarDoc("B2B", "RUC", "2012345"));
        assertEquals("DOCUMENTO_INVALIDO", corto.getCodigo());

        ErrorNegocio prefijo = assertThrows(ErrorNegocio.class, () -> validarDoc("B2B", "RUC", "30123456789"));
        assertEquals("DOCUMENTO_INVALIDO", prefijo.getCodigo());

        ErrorNegocio noNumerico = assertThrows(ErrorNegocio.class, () -> validarDoc("B2B", "RUC", "2012345678A"));
        assertEquals("DOCUMENTO_INVALIDO", noNumerico.getCodigo());

        ErrorNegocio b2bConDni = assertThrows(ErrorNegocio.class, () -> validarDoc("B2B", "DNI", "45678901"));
        assertEquals("DOCUMENTO_INVALIDO", b2bConDni.getCodigo());
    }

    @Test
    void dniValidoDe8DigitosAceptado() {
        assertDoesNotThrow(() -> validarDoc("B2C", "DNI", "45678901"));
    }

    @Test
    void dniInvalidoRechazadoConDocumentoInvalido() {
        ErrorNegocio corto = assertThrows(ErrorNegocio.class, () -> validarDoc("B2C", "DNI", "1234567"));
        assertEquals("DOCUMENTO_INVALIDO", corto.getCodigo());

        ErrorNegocio largo = assertThrows(ErrorNegocio.class, () -> validarDoc("B2C", "DNI", "123456789"));
        assertEquals("DOCUMENTO_INVALIDO", largo.getCodigo());

        ErrorNegocio alfanumerico = assertThrows(ErrorNegocio.class, () -> validarDoc("B2C", "DNI", "4567890A"));
        assertEquals("DOCUMENTO_INVALIDO", alfanumerico.getCodigo());
    }

    @Test
    void reclamoLibroExponeCamposYControlOptimistaVersion() throws NoSuchFieldException {
        ReclamoLibro r = new ReclamoLibro(42L, 2026, 7L, "LR-2026-000007", "RECLAMO",
                "Producto dañado", "Reposición", new BigDecimal("89.50"));
        assertEquals(42L, r.getCasoId());
        assertEquals(2026, r.getPeriodoAnual());
        assertEquals(7L, r.getCorrelativoAnual());
        assertEquals("LR-2026-000007", r.getCodigo());
        assertEquals("RECLAMO", r.getTipoRegistro());
        assertEquals("Producto dañado", r.getDetalleDisconformidad());
        assertEquals("Reposición", r.getPedidoConsumidor());
        assertEquals(new BigDecimal("89.50"), r.getMontoReclamado());
        assertNotNull(r.getCreadoEn());
        assertNull(r.getVersion());

        Field versionField = ReclamoLibro.class.getDeclaredField("version");
        assertTrue(versionField.isAnnotationPresent(Version.class));
    }
}
