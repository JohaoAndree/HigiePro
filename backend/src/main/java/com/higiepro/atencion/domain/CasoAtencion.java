package com.higiepro.atencion.domain;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import jakarta.persistence.Version;

import java.time.OffsetDateTime;

/** Caso de atención (consulta, reclamo, incidencia o devolución) con versión para bloqueo optimista (ESC-ATC-05). */
@Entity
@Table(schema = "atencion", name = "caso_atencion")
public class CasoAtencion {
    @Id private Long id;
    @Column(name = "codigo_caso") private String codigoCaso;
    @Column(name = "tipo_caso") private String tipoCaso;
    @Column(name = "cliente_id") private Long clienteId;
    @Column(name = "cliente_nombre") private String clienteNombre;
    @Column(name = "pedido_id") private Long pedidoId;
    @Column(name = "pedido_codigo") private String pedidoCodigo;
    @Column(name = "canal_origen") private String canalOrigen;
    @Column(name = "motivo_codigo") private String motivoCodigo;
    @Column(name = "motivo_descripcion") private String motivoDescripcion;
    private String descripcion;
    @Enumerated(EnumType.STRING) private EstadoCaso estado;
    private String prioridad;
    private String responsable;
    @Column(name = "registrado_por", updatable = false) private String registradoPor;
    @Column(name = "fecha_registro", updatable = false) private OffsetDateTime fechaRegistro;
    @Column(name = "actualizado_en") private OffsetDateTime actualizadoEn;
    @Column(name = "cerrado_en") private OffsetDateTime cerradoEn;
    @Column(name = "cerrado_por") private String cerradoPor;
    @Column(name = "resultado_cierre") private String resultadoCierre;
    @Version private Integer version;

    protected CasoAtencion() {}

    public CasoAtencion(Long id, String codigoCaso, String tipoCaso, Long clienteId, String clienteNombre, Long pedidoId, String pedidoCodigo,
                        String canalOrigen, String motivoCodigo, String motivoDescripcion, String descripcion, String prioridad, String usuario) {
        this.id = id;
        this.codigoCaso = codigoCaso;
        this.tipoCaso = tipoCaso;
        this.clienteId = clienteId;
        this.clienteNombre = clienteNombre;
        this.pedidoId = pedidoId;
        this.pedidoCodigo = pedidoCodigo;
        this.canalOrigen = canalOrigen;
        this.motivoCodigo = motivoCodigo;
        this.motivoDescripcion = motivoDescripcion;
        this.descripcion = descripcion;
        this.prioridad = prioridad;
        this.estado = EstadoCaso.REGISTRADO;
        this.registradoPor = usuario;
        this.fechaRegistro = OffsetDateTime.now();
        this.actualizadoEn = this.fechaRegistro;
    }

    /** Invariante de dominio (ESC-ATC-06): no se cierra un caso sin al menos una respuesta registrada. */
    public void cerrar(String usuario, String resultado, long respuestasRegistradas) {
        if (respuestasRegistradas <= 0) {
            throw new IllegalStateException("SIN_RESPUESTA");
        }
        if (!estado.puedePasarA(EstadoCaso.CERRADO)) {
            throw new IllegalStateException("TRANSICION_INVALIDA");
        }
        this.estado = EstadoCaso.CERRADO;
        this.cerradoEn = OffsetDateTime.now();
        this.cerradoPor = usuario;
        this.resultadoCierre = resultado;
        this.actualizadoEn = this.cerradoEn;
    }

    public void pasarA(EstadoCaso nuevo) {
        this.estado = nuevo;
        this.actualizadoEn = OffsetDateTime.now();
    }

    public void asignar(String responsable) {
        this.responsable = responsable;
        this.actualizadoEn = OffsetDateTime.now();
    }

    public Long getId() { return id; }
    public String getCodigoCaso() { return codigoCaso; }
    public String getTipoCaso() { return tipoCaso; }
    public Long getClienteId() { return clienteId; }
    public String getClienteNombre() { return clienteNombre; }
    public Long getPedidoId() { return pedidoId; }
    public String getPedidoCodigo() { return pedidoCodigo; }
    public String getCanalOrigen() { return canalOrigen; }
    public String getMotivoCodigo() { return motivoCodigo; }
    public String getMotivoDescripcion() { return motivoDescripcion; }
    public String getDescripcion() { return descripcion; }
    public EstadoCaso getEstado() { return estado; }
    public String getPrioridad() { return prioridad; }
    public String getResponsable() { return responsable; }
    public String getRegistradoPor() { return registradoPor; }
    public OffsetDateTime getFechaRegistro() { return fechaRegistro; }
    public OffsetDateTime getActualizadoEn() { return actualizadoEn; }
    public OffsetDateTime getCerradoEn() { return cerradoEn; }
    public String getCerradoPor() { return cerradoPor; }
    public String getResultadoCierre() { return resultadoCierre; }
    public Integer getVersion() { return version; }
}
