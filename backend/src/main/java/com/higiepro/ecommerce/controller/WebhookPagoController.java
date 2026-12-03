package com.higiepro.ecommerce.controller;

import com.higiepro.comun.Instancia;
import com.higiepro.integracion.api.PuertoPasarela;
import com.higiepro.integracion.api.PuertoPasarela.ResultadoCallback;
import com.higiepro.pedidos.api.GestionPedidos;
import com.higiepro.pedidos.api.GestionPedidos.ResultadoTransicion;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RestController;

import java.util.LinkedHashMap;
import java.util.Map;

/**
 * Webhook de la pasarela (ficticia). Integración autentica el callback (HMAC) y registra la transacción; luego
 * Pedidos aplica la transición de forma idempotente: un callback repetido no duplica pedidos, reservas ni cobros.
 * Supuesto de implementación: la orquestación del callback vive en M4 (canal que inició el pago) para evitar
 * una dependencia cíclica Integración ↔ Pedidos en el monolito modular.
 */
@RestController
public class WebhookPagoController {
    private final PuertoPasarela pasarela;
    private final GestionPedidos pedidos;
    private final Instancia instancia;

    public WebhookPagoController(PuertoPasarela pasarela, GestionPedidos pedidos, Instancia instancia) {
        this.pasarela = pasarela;
        this.pedidos = pedidos;
        this.instancia = instancia;
    }

    @PostMapping("/api/pagos/callback")
    public Map<String, Object> callback(@RequestBody String cuerpo, @RequestHeader(value = "X-Firma", required = false) String firma) {
        ResultadoCallback rc = pasarela.registrarCallback(cuerpo, firma);
        ResultadoTransicion t = "APROBADA".equals(rc.estadoTransaccion())
                ? pedidos.confirmarPagoAprobado(rc.pedidoId(), rc.referencia())
                : pedidos.cancelarPorPagoRechazado(rc.pedidoId(), rc.referencia());
        Map<String, Object> r = new LinkedHashMap<>();
        r.put("referencia", rc.referencia());
        r.put("pedidoId", rc.pedidoId());
        r.put("callbackDuplicado", rc.duplicado());
        r.put("callbacksRecibidos", rc.callbacksRecibidos());
        r.put("estadoTransaccion", rc.estadoTransaccion());
        r.put("transicionPedido", t.resultado());
        r.put("estadoPedido", t.estadoNuevo());
        r.put("instancia", instancia.nombre());
        return r;
    }
}
