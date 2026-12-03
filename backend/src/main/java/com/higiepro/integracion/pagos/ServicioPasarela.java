package com.higiepro.integracion.pagos;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.higiepro.comun.ErrorNegocio;
import com.higiepro.integracion.LogIntegracion;
import com.higiepro.integracion.api.PuertoPasarela;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;
import java.math.BigDecimal;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.HexFormat;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

/**
 * Adaptador de la pasarela de pagos (RES-03). Solo persiste referencia, monto y estado; sin PAN ni CVV.
 * Los callbacks se autentican con HMAC-SHA256 y se procesan de forma idempotente.
 */
@Service
public class ServicioPasarela implements PuertoPasarela {
    private final JdbcTemplate jdbc;
    private final ObjectMapper om;
    private final LogIntegracion log;
    private final String urlPublica;
    private final byte[] secreto;

    public ServicioPasarela(JdbcTemplate jdbc, ObjectMapper om, LogIntegracion log,
                            @Value("${higiepro.pasarela.url-publica}") String urlPublica,
                            @Value("${higiepro.pasarela.secreto}") String secreto) {
        this.jdbc = jdbc;
        this.om = om;
        this.log = log;
        this.urlPublica = urlPublica;
        this.secreto = secreto.getBytes(StandardCharsets.UTF_8);
    }

    private String url(String referencia, String pedidoCodigo, BigDecimal monto, long pedidoId) {
        return urlPublica + "/pagar?ref=" + referencia + "&pedido=" + pedidoCodigo + "&monto=" + monto.toPlainString()
                + "&retorno=" + URLEncoder.encode("/tienda/pedidos/" + pedidoId, StandardCharsets.UTF_8);
    }

    @Override
    @Transactional
    public InicioPago iniciar(long pedidoId, String pedidoCodigo, long clienteId, BigDecimal monto) {
        String referencia = "PAY-" + UUID.randomUUID().toString().replace("-", "").substring(0, 12).toUpperCase();
        jdbc.update("INSERT INTO integracion.transaccion_pago (referencia, pedido_id, pedido_codigo, cliente_id, monto, estado) VALUES (?,?,?,?,?, 'INICIADA')",
                referencia, pedidoId, pedidoCodigo, clienteId, monto);
        log.registrar("PASARELA", "INICIAR_PAGO", "PASARELA_FICTICIA", "OK", 0, referencia + " " + pedidoCodigo + " S/ " + monto);
        return new InicioPago(referencia, url(referencia, pedidoCodigo, monto, pedidoId), "INICIADA", monto, pedidoId, 0);
    }

    @Override
    public Optional<InicioPago> transaccionDePedido(long pedidoId) {
        List<Map<String, Object>> filas = jdbc.queryForList(
                "SELECT referencia, pedido_codigo, monto, estado, callbacks_recibidos FROM integracion.transaccion_pago WHERE pedido_id = ? ORDER BY id LIMIT 1", pedidoId);
        if (filas.isEmpty()) return Optional.empty();
        Map<String, Object> f = filas.get(0);
        String ref = (String) f.get("referencia");
        BigDecimal monto = (BigDecimal) f.get("monto");
        return Optional.of(new InicioPago(ref, url(ref, (String) f.get("pedido_codigo"), monto, pedidoId), (String) f.get("estado"), monto, pedidoId,
                ((Number) f.get("callbacks_recibidos")).intValue()));
    }

    @Override
    @Transactional
    public ResultadoCallback registrarCallback(String cuerpoJson, String firma) {
        if (firma == null || !MessageDigest.isEqual(hmac(cuerpoJson).getBytes(StandardCharsets.UTF_8), firma.trim().toLowerCase().getBytes(StandardCharsets.UTF_8))) {
            log.registrar("PASARELA", "CALLBACK", "PASARELA_FICTICIA", "FIRMA_INVALIDA", 0, "Callback rechazado");
            throw new ErrorNegocio(HttpStatus.UNAUTHORIZED, "FIRMA_INVALIDA", "La firma del callback no es válida.", Map.of());
        }
        JsonNode n;
        try {
            n = om.readTree(cuerpoJson);
        } catch (Exception e) {
            throw ErrorNegocio.invalido("CALLBACK_INVALIDO", "Cuerpo del callback no es JSON válido");
        }
        String referencia = n.path("referencia").asText();
        String resultado = n.path("resultado").asText();
        if (!"APROBADO".equals(resultado) && !"RECHAZADO".equals(resultado)) {
            throw ErrorNegocio.invalido("CALLBACK_INVALIDO", "Resultado desconocido: " + resultado);
        }
        List<Map<String, Object>> filas = jdbc.queryForList(
                "SELECT id, pedido_id, monto, estado FROM integracion.transaccion_pago WHERE referencia = ? FOR UPDATE", referencia);
        if (filas.isEmpty()) throw ErrorNegocio.noEncontrado("TRANSACCION_NO_EXISTE", "Referencia de pago desconocida: " + referencia);
        Map<String, Object> f = filas.get(0);
        long pedidoId = ((Number) f.get("pedido_id")).longValue();
        String estado = (String) f.get("estado");
        boolean duplicado = !"INICIADA".equals(estado);
        if (duplicado) {
            jdbc.update("UPDATE integracion.transaccion_pago SET callbacks_recibidos = callbacks_recibidos + 1, callbacks_duplicados = callbacks_duplicados + 1, actualizada_en = clock_timestamp() WHERE referencia = ?", referencia);
        } else {
            BigDecimal monto = (BigDecimal) f.get("monto");
            if (n.hasNonNull("monto") && new BigDecimal(n.path("monto").asText()).compareTo(monto) != 0) {
                throw ErrorNegocio.conflicto("MONTO_INCONSISTENTE", "El monto del callback no coincide con la transacción");
            }
            estado = "APROBADO".equals(resultado) ? "APROBADA" : "RECHAZADA";
            jdbc.update("UPDATE integracion.transaccion_pago SET estado = ?, id_pasarela = ?, callbacks_recibidos = callbacks_recibidos + 1, actualizada_en = clock_timestamp() WHERE referencia = ?",
                    estado, n.path("idPasarela").asText(null), referencia);
        }
        Integer recibidos = jdbc.queryForObject("SELECT callbacks_recibidos FROM integracion.transaccion_pago WHERE referencia = ?", Integer.class, referencia);
        log.registrar("PASARELA", "CALLBACK", "PASARELA_FICTICIA", duplicado ? "DUPLICADO" : "OK", 0, referencia + " " + resultado);
        return new ResultadoCallback(referencia, pedidoId, estado, duplicado, recibidos == null ? 0 : recibidos);
    }

    String hmac(String cuerpo) {
        try {
            Mac mac = Mac.getInstance("HmacSHA256");
            mac.init(new SecretKeySpec(secreto, "HmacSHA256"));
            return HexFormat.of().formatHex(mac.doFinal(cuerpo.getBytes(StandardCharsets.UTF_8)));
        } catch (Exception e) {
            throw new IllegalStateException(e);
        }
    }
}
