package com.higiepro.pedidos.domain;

import jakarta.persistence.CascadeType;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Id;
import jakarta.persistence.OneToMany;
import jakarta.persistence.OrderBy;
import jakarta.persistence.Table;
import jakarta.persistence.Version;

import java.math.BigDecimal;
import java.time.OffsetDateTime;
import java.util.ArrayList;
import java.util.List;

/** Agregado Pedido (4.2 D3): cliente, canal, estado, totales y versión para bloqueo optimista (ESC-PED-05). */
@Entity
@Table(schema = "pedidos", name = "pedido")
public class Pedido {
    @Id
    private Long id;
    private String codigo;
    @Column(name = "cliente_id") private Long clienteId;
    @Column(name = "cliente_nombre") private String clienteNombre;
    @Column(name = "tipo_cliente") private String tipoCliente;
    private String canal;
    private String sede;
    @Enumerated(EnumType.STRING) private EstadoPedido estado;
    private BigDecimal total;
    @Column(name = "descuento_pct") private BigDecimal descuentoPct;
    private String observacion;
    @Column(name = "stock_verificado") private boolean stockVerificado;
    @Column(name = "clave_operacion") private String claveOperacion;
    @Column(name = "vence_pago_en") private OffsetDateTime vencePagoEn;
    @Column(name = "creado_en", updatable = false) private OffsetDateTime creadoEn;
    @Column(name = "creado_por", updatable = false) private String creadoPor;
    @Column(name = "confirmado_en") private OffsetDateTime confirmadoEn;
    @Column(name = "actualizado_en") private OffsetDateTime actualizadoEn;
    @Column(name = "actualizado_por") private String actualizadoPor;
    @Version private Integer version;

    @OneToMany(mappedBy = "pedido", cascade = CascadeType.ALL, orphanRemoval = true)
    @OrderBy("sku ASC")
    private List<DetallePedido> detalles = new ArrayList<>();

    protected Pedido() {}

    public Pedido(Long id, String codigo, Long clienteId, String clienteNombre, String tipoCliente, String canal, String sede,
                  BigDecimal descuentoPct, String observacion, String usuario) {
        this.id = id;
        this.codigo = codigo;
        this.clienteId = clienteId;
        this.clienteNombre = clienteNombre;
        this.tipoCliente = tipoCliente;
        this.canal = canal;
        this.sede = sede;
        this.estado = EstadoPedido.PENDIENTE;
        this.total = BigDecimal.ZERO;
        this.descuentoPct = descuentoPct == null ? BigDecimal.ZERO : descuentoPct;
        this.observacion = observacion;
        this.creadoEn = OffsetDateTime.now();
        this.creadoPor = usuario;
        this.actualizadoEn = this.creadoEn;
        this.actualizadoPor = usuario;
    }

    public void agregarDetalle(DetallePedido d) {
        d.asignarPedido(this);
        detalles.add(d);
        recalcularTotal();
    }

    public void recalcularTotal() {
        this.total = detalles.stream().map(DetallePedido::getSubtotal).reduce(BigDecimal.ZERO, BigDecimal::add);
    }

    public void cambiarEstado(EstadoPedido nuevo, String usuario) {
        this.estado = nuevo;
        tocar(usuario);
    }

    public void tocar(String usuario) {
        this.actualizadoEn = OffsetDateTime.now();
        this.actualizadoPor = usuario;
    }

    public Long getId() { return id; }
    public String getCodigo() { return codigo; }
    public Long getClienteId() { return clienteId; }
    public String getClienteNombre() { return clienteNombre; }
    public String getTipoCliente() { return tipoCliente; }
    public String getCanal() { return canal; }
    public String getSede() { return sede; }
    public EstadoPedido getEstado() { return estado; }
    public BigDecimal getTotal() { return total; }
    public BigDecimal getDescuentoPct() { return descuentoPct; }
    public String getObservacion() { return observacion; }
    public void setObservacion(String o) { this.observacion = o; }
    public boolean isStockVerificado() { return stockVerificado; }
    public void setStockVerificado(boolean v) { this.stockVerificado = v; }
    public String getClaveOperacion() { return claveOperacion; }
    public void setClaveOperacion(String c) { this.claveOperacion = c; }
    public OffsetDateTime getVencePagoEn() { return vencePagoEn; }
    public void setVencePagoEn(OffsetDateTime v) { this.vencePagoEn = v; }
    public OffsetDateTime getCreadoEn() { return creadoEn; }
    public String getCreadoPor() { return creadoPor; }
    public OffsetDateTime getConfirmadoEn() { return confirmadoEn; }
    public void setConfirmadoEn(OffsetDateTime c) { this.confirmadoEn = c; }
    public OffsetDateTime getActualizadoEn() { return actualizadoEn; }
    public String getActualizadoPor() { return actualizadoPor; }
    public Integer getVersion() { return version; }
    public List<DetallePedido> getDetalles() { return detalles; }
}
