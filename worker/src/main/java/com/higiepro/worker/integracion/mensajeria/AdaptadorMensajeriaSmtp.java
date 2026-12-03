package com.higiepro.worker.integracion.mensajeria;

import com.higiepro.worker.integracion.ResilienciaProveedor;
import io.github.resilience4j.bulkhead.Bulkhead;
import io.github.resilience4j.circuitbreaker.CircuitBreaker;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.mail.SimpleMailMessage;
import org.springframework.mail.javamail.JavaMailSender;
import org.springframework.stereotype.Component;

/**
 * Adaptador de mensajería SMTP/JavaMail (Mailpit en local o servidor SMTP productivo, V-22),
 * protegido con Resilience4j 2.2 (timeout 2 s, bulkhead 10).
 */
@Component
public class AdaptadorMensajeriaSmtp implements PuertoMensajeria {
    private final JavaMailSender mailSender;
    private final String remitente;
    private final ResilienciaProveedor resiliencia;

    public AdaptadorMensajeriaSmtp(JavaMailSender mailSender,
                                   @Value("${higiepro.mensajeria.remitente:notificaciones@higiepro.example}") String remitente,
                                   @Value("${higiepro.resilience.timeout-ms:2000}") long timeoutMs,
                                   @Value("${higiepro.resilience.bulkhead-max:10}") int bulkheadMax) {
        this.mailSender = mailSender;
        this.remitente = remitente;
        this.resiliencia = new ResilienciaProveedor("mensajeria-smtp", timeoutMs, bulkheadMax);
    }

    @Override public String nombre() { return "SMTP"; }
    @Override public String urlSalud() { return null; }
    @Override public CircuitBreaker circuitBreaker() { return resiliencia.circuitBreaker(); }
    @Override public Bulkhead bulkhead() { return resiliencia.bulkhead(); }

    @Override
    public ResultadoEnvio enviar(Mensaje m) throws Exception {
        return resiliencia.ejecutar(() -> {
            SimpleMailMessage correo = new SimpleMailMessage();
            correo.setFrom(remitente);
            correo.setTo(m.destinatario());
            correo.setSubject(m.asunto());
            correo.setText(m.cuerpo());
            mailSender.send(correo);
            return new ResultadoEnvio("smtp-" + m.claveIdempotencia(), 250);
        });
    }
}
