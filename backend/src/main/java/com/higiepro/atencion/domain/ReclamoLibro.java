package com.higiepro.atencion.domain;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import jakarta.persistence.Version;

import java.math.BigDecimal;
import java.time.OffsetDateTime;

/** Registro del Libro de Reclamaciones (RES-02) con control de concurrencia optimista (@Version, V-09). */
@Entity
@Table(schema = "atencion", name = "reclamo_libro")
public class ReclamoLibro {
    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "caso_id", nullable = false, unique = true)
    private Long casoId;

    @Column(name = "periodo_anual", nullable = false)
    private Integer periodoAnual;

    @Column(name = "correlativo_anual", nullable = false)
    private Long correlativoAnual;

    @Column(nullable = false, unique = true)
    private String codigo;

    @Column(name = "tipo_registro", nullable = false)
    private String tipoRegistro;

    @Column(name = "detalle_disconformidad", nullable = false)
    private String detalleDisconformidad;

    @Column(name = "pedido_consumidor")
    private String pedidoConsumidor;

    @Column(name = "monto_reclamado")
    private BigDecimal montoReclamado;

    @Column(name = "creado_en", updatable = false)
    private OffsetDateTime creadoEn;

    @Version
    private Integer version;

    protected ReclamoLibro() {}

    public ReclamoLibro(Long casoId, Integer periodoAnual, Long correlativoAnual, String codigo,
                        String tipoRegistro, String detalleDisconformidad, String pedidoConsumidor,
                        BigDecimal montoReclamado) {
        this.casoId = casoId;
        this.periodoAnual = periodoAnual;
        this.correlativoAnual = correlativoAnual;
        this.codigo = codigo;
        this.tipoRegistro = tipoRegistro;
        this.detalleDisconformidad = detalleDisconformidad;
        this.pedidoConsumidor = pedidoConsumidor;
        this.montoReclamado = montoReclamado;
        this.creadoEn = OffsetDateTime.now();
    }

    public Long getId() { return id; }
    public Long getCasoId() { return casoId; }
    public Integer getPeriodoAnual() { return periodoAnual; }
    public Long getCorrelativoAnual() { return correlativoAnual; }
    public String getCodigo() { return codigo; }
    public String getTipoRegistro() { return tipoRegistro; }
    public String getDetalleDisconformidad() { return detalleDisconformidad; }
    public String getPedidoConsumidor() { return pedidoConsumidor; }
    public BigDecimal getMontoReclamado() { return montoReclamado; }
    public OffsetDateTime getCreadoEn() { return creadoEn; }
    public Integer getVersion() { return version; }
}
