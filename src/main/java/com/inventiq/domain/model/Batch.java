/*
 * Click nbfs://nbhost/SystemFileSystem/Templates/Licenses/license-default.txt to change this license
 * Click nbfs://nbhost/SystemFileSystem/Templates/Classes/Class.java to edit this template
 */
package com.inventiq.domain.model;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.util.Objects;

public class Batch {

    private static final BigDecimal HUNDRED = new BigDecimal("100");

    private Long id;
    private Long productId;
    private int quantityReceived;
    private int quantityRemaining;
    private LocalDate expirationDate;   // null si el producto no es perecedero
    private Instant receivedAt;
    private BigDecimal unitCost;
    private BigDecimal discountPercent;
    private Long purchaseOrderId;       // null si el lote no vino de una orden
    private Long version;
    private boolean manualDiscount;     // true si el descuento lo decidió el administrador (B13)

    /** Lote con descuento automático: es el caso normal al recibir un pedido. */
    public Batch(Long id, Long productId, int quantityReceived, int quantityRemaining,
                 LocalDate expirationDate, Instant receivedAt, BigDecimal unitCost,
                 BigDecimal discountPercent, Long purchaseOrderId, Long version) {
        this(id, productId, quantityReceived, quantityRemaining, expirationDate, receivedAt, unitCost,
                discountPercent, purchaseOrderId, version, false);
    }

    public Batch(Long id, Long productId, int quantityReceived, int quantityRemaining,
                 LocalDate expirationDate, Instant receivedAt, BigDecimal unitCost,
                 BigDecimal discountPercent, Long purchaseOrderId, Long version,
                 boolean manualDiscount) {
        this.id = id;
        this.productId = Objects.requireNonNull(productId, "productId es obligatorio");
        if (quantityReceived < 0) {
            throw new IllegalArgumentException("quantityReceived no puede ser negativo");
        }
        if (quantityRemaining < 0 || quantityRemaining > quantityReceived) {
            throw new IllegalArgumentException(
                    "quantityRemaining debe estar entre 0 y quantityReceived");
        }
        this.quantityReceived = quantityReceived;
        this.quantityRemaining = quantityRemaining;
        this.expirationDate = expirationDate;
        this.receivedAt = Objects.requireNonNull(receivedAt, "receivedAt es obligatorio");
        this.unitCost = Objects.requireNonNull(unitCost, "unitCost es obligatorio");
        if (unitCost.signum() < 0) {
            throw new IllegalArgumentException("unitCost no puede ser negativo");
        }
        this.discountPercent = validatePercent(
                discountPercent == null ? BigDecimal.ZERO : discountPercent);
        this.purchaseOrderId = purchaseOrderId;
        this.version = version;
        this.manualDiscount = manualDiscount;
    }

    /** Descuenta unidades de este lote. El orden FIFO entre lotes lo decide la regla de B. */
    public void consume(int quantity) {
        if (quantity <= 0) {
            throw new IllegalArgumentException("quantity debe ser mayor que 0");
        }
        if (quantity > quantityRemaining) {
            throw new IllegalStateException("El lote " + id + " solo tiene "
                    + quantityRemaining + " unidades");
        }
        this.quantityRemaining -= quantity;
    }

    /** Parte B: devuelve unidades a este lote (al cancelar una venta). Nunca supera lo recibido. */
    public void restore(int quantity) {
        if (quantity <= 0) {
            throw new IllegalArgumentException("quantity debe ser mayor que 0");
        }
        if (quantityRemaining + quantity > quantityReceived) {
            throw new IllegalStateException("El lote " + id + " no puede tener más de "
                    + quantityReceived + " unidades");
        }
        this.quantityRemaining += quantity;
    }

    public boolean isDepleted() {
        return quantityRemaining == 0;
    }

    public boolean hasExpirationDate() {
        return expirationDate != null;
    }

    public boolean isExpired(LocalDate today) {
        return expirationDate != null && expirationDate.isBefore(today);
    }

    /**
     * Descuento automático. Qué porcentaje aplicar lo decide ExpiryDiscountCalculator (B12).
     * Nunca pisa lo que decidió el administrador.
     */
    public void applyDiscount(BigDecimal percent) {
        if (manualDiscount) {
            throw new IllegalStateException("El descuento del lote " + id
                    + " lo decidió el administrador");
        }
        this.discountPercent = validatePercent(percent);
    }

    /** El administrador fija el descuento; 0 significa que decidió no descontar (US-04 esc. 2). */
    public void setManualDiscount(BigDecimal percent) {
        this.discountPercent = validatePercent(percent);
        this.manualDiscount = true;
    }

    /** Vuelve al descuento automático: el porcentaje actual queda hasta la próxima revisión. */
    public void resumeAutomaticDiscount() {
        this.manualDiscount = false;
    }

    private static BigDecimal validatePercent(BigDecimal percent) {
        Objects.requireNonNull(percent, "discountPercent es obligatorio");
        if (percent.signum() < 0 || percent.compareTo(HUNDRED) > 0) {
            throw new IllegalArgumentException("discountPercent debe estar entre 0 y 100");
        }
        return percent;
    }

    public Long getId() { return id; }
    public Long getProductId() { return productId; }
    public int getQuantityReceived() { return quantityReceived; }
    public int getQuantityRemaining() { return quantityRemaining; }
    public LocalDate getExpirationDate() { return expirationDate; }
    public Instant getReceivedAt() { return receivedAt; }
    public BigDecimal getUnitCost() { return unitCost; }
    public BigDecimal getDiscountPercent() { return discountPercent; }
    public Long getPurchaseOrderId() { return purchaseOrderId; }
    public Long getVersion() { return version; }
    public boolean isManualDiscount() { return manualDiscount; }

    @Override
    public boolean equals(Object o) {
        if (this == o) return true;
        if (!(o instanceof Batch other)) return false;
        return id != null && id.equals(other.id);
    }

    @Override
    public int hashCode() {
        return getClass().hashCode();
    }
}