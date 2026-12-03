package com.higiepro.clientes.domain;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import jakarta.persistence.Version;

import java.time.OffsetDateTime;

/** Maestro de clientes B2B/B2C (4.1 D3). La columna version implementa el bloqueo optimista (ESC-CRM-05). */
@Entity
@Table(schema = "crm", name = "cliente")
public class Cliente {
    @Id
    private Long id;
    private String codigo;
    @Column(name = "tipo_cliente") private String tipoCliente;
    @Column(name = "tipo_documento", updatable = false) private String tipoDocumento;
    @Column(name = "numero_documento", updatable = false) private String numeroDocumento;
    @Column(name = "razon_social") private String razonSocial;
    @Column(name = "nombre_comercial") private String nombreComercial;
    private String telefono;
    private String correo;
    private String direccion;
    private String ciudad;
    private String estado;
    @Column(name = "creado_en", updatable = false) private OffsetDateTime creadoEn;
    @Column(name = "creado_por", updatable = false) private String creadoPor;
    @Column(name = "actualizado_en") private OffsetDateTime actualizadoEn;
    @Column(name = "actualizado_por") private String actualizadoPor;
    @Version private Integer version;

    protected Cliente() {}

    public Cliente(Long id, String codigo, String tipoCliente, String tipoDocumento, String numeroDocumento, String razonSocial,
                   String nombreComercial, String telefono, String correo, String direccion, String ciudad, String usuario) {
        this.id = id;
        this.codigo = codigo;
        this.tipoCliente = tipoCliente;
        this.tipoDocumento = tipoDocumento;
        this.numeroDocumento = numeroDocumento;
        this.razonSocial = razonSocial;
        this.nombreComercial = nombreComercial;
        this.telefono = telefono;
        this.correo = correo;
        this.direccion = direccion;
        this.ciudad = ciudad;
        this.estado = "ACTIVO";
        this.creadoEn = OffsetDateTime.now();
        this.creadoPor = usuario;
        this.actualizadoEn = this.creadoEn;
        this.actualizadoPor = usuario;
    }

    public void tocar(String usuario) {
        this.actualizadoEn = OffsetDateTime.now();
        this.actualizadoPor = usuario;
    }

    public Long getId() { return id; }
    public String getCodigo() { return codigo; }
    public String getTipoCliente() { return tipoCliente; }
    public String getTipoDocumento() { return tipoDocumento; }
    public String getNumeroDocumento() { return numeroDocumento; }
    public String getRazonSocial() { return razonSocial; }
    public void setRazonSocial(String v) { this.razonSocial = v; }
    public String getNombreComercial() { return nombreComercial; }
    public void setNombreComercial(String v) { this.nombreComercial = v; }
    public String getTelefono() { return telefono; }
    public void setTelefono(String v) { this.telefono = v; }
    public String getCorreo() { return correo; }
    public void setCorreo(String v) { this.correo = v; }
    public String getDireccion() { return direccion; }
    public void setDireccion(String v) { this.direccion = v; }
    public String getCiudad() { return ciudad; }
    public void setCiudad(String v) { this.ciudad = v; }
    public String getEstado() { return estado; }
    public void setEstado(String v) { this.estado = v; }
    public OffsetDateTime getCreadoEn() { return creadoEn; }
    public String getCreadoPor() { return creadoPor; }
    public OffsetDateTime getActualizadoEn() { return actualizadoEn; }
    public String getActualizadoPor() { return actualizadoPor; }
    public Integer getVersion() { return version; }
}
