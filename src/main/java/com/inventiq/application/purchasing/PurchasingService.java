/*
 * Click nbfs://nbhost/SystemFileSystem/Templates/Licenses/license-default.txt to change this license
 * Click nbfs://nbhost/SystemFileSystem/Templates/Classes/Interface.java to edit this template
 */
// PurchasingService.java
package com.inventiq.application.purchasing;

import java.math.BigDecimal;
import java.util.List;

import com.inventiq.domain.model.Batch;
import com.inventiq.domain.model.PurchaseOrder;
import com.inventiq.domain.model.Settings;

public interface PurchasingService {

    Settings getSettings();

    Settings updateSettings(Settings newSettings, Long adminUserId);

    void adjustStock(Long productId, Long batchId, int newQuantity, String reason, Long adminUserId);

    List<Batch> batchesOf(Long productId);

    PurchaseOrder updateOrderLines(Long orderId, List<OrderLineEdit> edits);

    PurchaseOrder approveOrder(Long orderId, Long adminUserId);

    SupplierMessage buildSupplierMessage(Long orderId);

    PurchaseOrder sendOrder(Long orderId, Long adminUserId);

    PurchaseOrder confirmReceipt(Long orderId, List<ReceiptLine> lines, Long adminUserId);

    List<PurchaseOrder> ordersAwaitingReception();

    PurchaseOrder getOrder(Long orderId);

    List<PurchaseOrder> allOrders();

    PurchaseOrder closeOrder(Long orderId, Long adminUserId);

    boolean needsBudgetDecision(Long orderId);

    /** Borrador que no cabe en lo que queda del presupuesto de la semana (o que el análisis aplazó). */
    boolean isOverBudget(Long orderId);

    /** Borrador que no llega al pedido mínimo del proveedor: no se aprueba directo. */
    boolean isBelowMinimum(Long orderId);

    /** Cuánto le falta al borrador para el mínimo del proveedor, en texto; null si ya llega. */
    String minimumShortfall(Long orderId);

    /** Lo que queda del presupuesto semanal: el semanal menos lo aprobado desde el lunes. */
    BigDecimal remainingWeeklyBudget();

    PurchaseOrder continueDespiteBudget(Long orderId, Long adminUserId);

    PurchaseOrder deferToNextPeriod(Long orderId, Long adminUserId);

    PurchaseOrder cancelOrder(Long orderId, Long adminUserId);

    List<PendingDraft> pendingDrafts();
}
