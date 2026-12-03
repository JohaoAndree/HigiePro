package com.higiepro.comun;

import org.springframework.http.HttpStatus;

import java.util.LinkedHashMap;
import java.util.Map;

/** Error de negocio con código estable para que las interfaces muestren un resultado identificable. */
public class ErrorNegocio extends RuntimeException {
    private final HttpStatus status;
    private final String codigo;
    private final Map<String, Object> detalle;

    public ErrorNegocio(HttpStatus status, String codigo, String mensaje, Map<String, Object> detalle) {
        super(mensaje);
        this.status = status;
        this.codigo = codigo;
        this.detalle = detalle == null ? Map.of() : new LinkedHashMap<>(detalle);
    }

    public static ErrorNegocio noEncontrado(String codigo, String mensaje) {
        return new ErrorNegocio(HttpStatus.NOT_FOUND, codigo, mensaje, Map.of());
    }

    public static ErrorNegocio invalido(String codigo, String mensaje) {
        return new ErrorNegocio(HttpStatus.BAD_REQUEST, codigo, mensaje, Map.of());
    }

    public static ErrorNegocio invalido(String codigo, String mensaje, Map<String, Object> detalle) {
        return new ErrorNegocio(HttpStatus.BAD_REQUEST, codigo, mensaje, detalle);
    }

    public static ErrorNegocio conflicto(String codigo, String mensaje) {
        return new ErrorNegocio(HttpStatus.CONFLICT, codigo, mensaje, Map.of());
    }

    public static ErrorNegocio conflicto(String codigo, String mensaje, Map<String, Object> detalle) {
        return new ErrorNegocio(HttpStatus.CONFLICT, codigo, mensaje, detalle);
    }

    public HttpStatus getStatus() { return status; }
    public String getCodigo() { return codigo; }
    public Map<String, Object> getDetalle() { return detalle; }
}
