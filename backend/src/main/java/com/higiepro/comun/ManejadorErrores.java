package com.higiepro.comun;

import com.higiepro.seguridad.BitacoraAcceso;
import jakarta.servlet.http.HttpServletRequest;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.dao.OptimisticLockingFailureException;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.http.converter.HttpMessageNotReadableException;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.authorization.AuthorizationDeniedException;
import org.springframework.validation.FieldError;
import org.springframework.web.bind.MethodArgumentNotValidException;
import org.springframework.web.bind.MissingRequestHeaderException;
import org.springframework.web.bind.MissingServletRequestParameterException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;
import org.springframework.web.method.annotation.MethodArgumentTypeMismatchException;
import org.springframework.web.servlet.resource.NoResourceFoundException;

import java.time.OffsetDateTime;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** Respuestas de error homogéneas: código estable + mensaje legible + detalle. Nunca expone datos restringidos. */
@RestControllerAdvice
public class ManejadorErrores {
    private static final Logger log = LoggerFactory.getLogger(ManejadorErrores.class);
    private static final Pattern RESTRICCION = Pattern.compile("constraint \"([a-z0-9_]+)\"");
    private final BitacoraAcceso bitacora;
    private final Instancia instancia;

    public ManejadorErrores(BitacoraAcceso bitacora, Instancia instancia) {
        this.bitacora = bitacora;
        this.instancia = instancia;
    }

    private ResponseEntity<Map<String, Object>> cuerpo(HttpStatus status, String codigo, String mensaje, Map<String, Object> detalle) {
        Map<String, Object> b = new LinkedHashMap<>();
        b.put("codigo", codigo);
        b.put("mensaje", mensaje);
        if (detalle != null && !detalle.isEmpty()) b.put("detalle", detalle);
        b.put("instancia", instancia.nombre());
        b.put("fecha", OffsetDateTime.now().toString());
        return ResponseEntity.status(status).body(b);
    }

    @ExceptionHandler(ErrorNegocio.class)
    public ResponseEntity<Map<String, Object>> negocio(ErrorNegocio e) {
        return cuerpo(e.getStatus(), e.getCodigo(), e.getMessage(), e.getDetalle());
    }

    @ExceptionHandler({AccessDeniedException.class, AuthorizationDeniedException.class})
    public ResponseEntity<Map<String, Object>> denegado(RuntimeException e, HttpServletRequest req) {
        bitacora.registrar(req, 403, e.getMessage());
        return cuerpo(HttpStatus.FORBIDDEN, "ACCESO_DENEGADO", "Su rol o identidad no permite esta operación.", null);
    }

    @ExceptionHandler(MethodArgumentNotValidException.class)
    public ResponseEntity<Map<String, Object>> validacion(MethodArgumentNotValidException e) {
        Map<String, Object> campos = new LinkedHashMap<>();
        for (FieldError f : e.getBindingResult().getFieldErrors()) {
            campos.putIfAbsent(f.getField(), f.getDefaultMessage());
        }
        return cuerpo(HttpStatus.BAD_REQUEST, "VALIDACION", "Revise los campos obligatorios o con formato incorrecto.", Map.of("campos", campos));
    }

    @ExceptionHandler({OptimisticLockingFailureException.class, jakarta.persistence.OptimisticLockException.class, org.hibernate.StaleStateException.class})
    public ResponseEntity<Map<String, Object>> versionConcurrente(Exception e) {
        return cuerpo(HttpStatus.CONFLICT, "CONFLICTO_VERSION",
                "Otro usuario modificó este registro mientras usted lo editaba. Sus cambios no se aplicaron; recargue para ver la versión vigente.", null);
    }

    /** Excepciones JPA sin traducir (flush explícito): versión concurrente o restricción de la base de datos. */
    @ExceptionHandler(jakarta.persistence.PersistenceException.class)
    public ResponseEntity<Map<String, Object>> persistencia(jakarta.persistence.PersistenceException e) {
        Throwable t = e;
        while (t != null) {
            if (t instanceof org.hibernate.StaleStateException || t instanceof jakarta.persistence.OptimisticLockException) {
                return versionConcurrente(e);
            }
            if (t instanceof org.hibernate.exception.ConstraintViolationException cv) {
                Map<String, Object> det = new LinkedHashMap<>();
                if (cv.getConstraintName() != null) det.put("restriccion", cv.getConstraintName());
                return cuerpo(HttpStatus.CONFLICT, "RESTRICCION_DATOS", "La base de datos rechazó la operación para proteger la integridad de los datos.", det);
            }
            t = t.getCause();
        }
        return general(e);
    }

    @ExceptionHandler(DataIntegrityViolationException.class)
    public ResponseEntity<Map<String, Object>> integridad(DataIntegrityViolationException e) {
        String msg = e.getMostSpecificCause().getMessage();
        String restriccion = null;
        Matcher m = RESTRICCION.matcher(msg == null ? "" : msg);
        if (m.find()) restriccion = m.group(1);
        log.info("Restricción de base de datos aplicada: {}", restriccion);
        Map<String, Object> det = new LinkedHashMap<>();
        if (restriccion != null) det.put("restriccion", restriccion);
        return cuerpo(HttpStatus.CONFLICT, "RESTRICCION_DATOS", "La base de datos rechazó la operación para proteger la integridad de los datos.", det);
    }

    @ExceptionHandler({HttpMessageNotReadableException.class, MethodArgumentTypeMismatchException.class,
            MissingServletRequestParameterException.class, MissingRequestHeaderException.class})
    public ResponseEntity<Map<String, Object>> solicitudInvalida(Exception e) {
        return cuerpo(HttpStatus.BAD_REQUEST, "SOLICITUD_INVALIDA", "La solicitud no tiene el formato esperado: " + e.getMessage(), null);
    }

    @ExceptionHandler(NoResourceFoundException.class)
    public ResponseEntity<Map<String, Object>> noEncontrado(NoResourceFoundException e) {
        return cuerpo(HttpStatus.NOT_FOUND, "NO_ENCONTRADO", "Recurso no encontrado.", null);
    }

    @ExceptionHandler(Exception.class)
    public ResponseEntity<Map<String, Object>> general(Exception e) {
        log.error("Error no controlado", e);
        return cuerpo(HttpStatus.INTERNAL_SERVER_ERROR, "ERROR_INTERNO", "Ocurrió un error inesperado. Intente nuevamente.", null);
    }
}
