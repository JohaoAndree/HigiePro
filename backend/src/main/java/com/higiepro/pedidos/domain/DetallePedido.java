package com.higiepro.pedidos.domain;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.FetchType;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.ManyToOne;
import jakarta.persistence.SequenceGenerator;
import jakarta.persistence.Table;

import java.math.BigDecimal;
import java.math.RoundingMode;

/** Línea del pedido: producto, cantidad (> 0) y precio aplicado. */
@Entity
@Table(schema = "pedidos", name = "detalle_pedido")
public class DetallePedido {
    @Id
    @GeneratedValue(strategy = GenerationType.SEQUENCE, generator = "detalle_seq")
    @SequenceGenerator(name = "detalle_seq", sequenceName = "pedidos.detalle_pedido_id_seq", allocationSize = 1)
    private Long id;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "pedido_id")
    private Pedido pedido;

    private String sku;
    private String descripcion;
    private String unidad;
    private int cantidad;
    @Column(name = "precio_lista") private BigDecimal precioLista;
    @Column(name = "precio_unitario") private BigDecimal precioUnitario;
    private BigDecimal subtotal;

    protected DetallePedido() {}

    public DetallePedido(String sku, String descripcion, String unidad, int cantidad, BigDecimal precioLista, BigDecimal precioUnitario) {
        this.sku = sku;
        this.descripcion = descripcion;
        this.unidad = unidad;
        this.precioLista = precioLista;
        this.precioUnitario = precioUnitario.setScale(2, RoundingMode.HALF_UP);
        actualizarCantidad(cantidad);
    }

    void asignarPedido(Pedido p) { this.pedido = p; }

    public void actualizarCantidad(int cantidad) {
        if (cantidad <= 0) throw new IllegalArgumentException("La cantidad debe ser mayor a cero");
        this.cantidad = cantidad;
        this.subtotal = precioUnitario.multiply(BigDecimal.valueOf(cantidad)).setScale(2, RoundingMode.HALF_UP);
    }

    public Long getId() { return id; }
    public String getSku() { return sku; }
    public String getDescripcion() { return descripcion; }
    public String getUnidad() { return unidad; }
    public int getCantidad() { return cantidad; }
    public BigDecimal getPrecioLista() { return precioLista; }
    public BigDecimal getPrecioUnitario() { return precioUnitario; }
    public BigDecimal getSubtotal() { return subtotal; }
}
