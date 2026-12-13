package com.inventiq.application.purchasing;

import com.inventiq.application.Pesos;
import com.inventiq.application.WeeklyBudget;
import java.math.BigDecimal;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Objects;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import com.inventiq.domain.model.Alert;
import com.inventiq.domain.model.AlertType;
import com.inventiq.domain.model.AuditAction;
import com.inventiq.domain.model.Batch;
import com.inventiq.domain.model.OrderStatus;
import com.inventiq.domain.model.Product;
import com.inventiq.domain.model.PurchaseOrder;
import com.inventiq.domain.model.PurchaseOrderLine;
import com.inventiq.domain.model.Settings;
import com.inventiq.domain.model.Supplier;
import com.inventiq.domain.port.AlertRepository;
import com.inventiq.domain.port.AlertService;
import com.inventiq.domain.port.AuditRecorder;
import com.inventiq.domain.port.BatchRepository;
import com.inventiq.domain.port.MessageNotifier;
import com.inventiq.domain.port.NotificationResult;
import com.inventiq.domain.port.ProductRepository;
import com.inventiq.domain.port.PurchaseOrderRepository;
import com.inventiq.domain.port.SettingsRepository;
import com.inventiq.domain.port.SupplierRepository;



/**
 * Compras y administración (parte D). Lee y guarda por los puertos, deja las reglas al dominio
 * (Settings, Batch, PurchaseOrder) y audita cada cambio administrativo. Solo orquesta.
 */
@Service
public class PurchasingServiceImpl implements PurchasingService {

    private final SettingsRepository settings;
    private final BatchRepository batches;
    private final PurchaseOrderRepository orders;
    private final ProductRepository products;
    private final SupplierRepository suppliers;
    private final MessageNotifier notifier;
    private final AlertService alerts;
        private final AlertRepository alertRepository;
    private final AuditRecorder audit;
    private final Clock clock;

    public PurchasingServiceImpl(SettingsRepository settings, BatchRepository batches,
                                 PurchaseOrderRepository orders, ProductRepository products,
                                 SupplierRepository suppliers, MessageNotifier notifier,
                                 AlertService alerts, AlertRepository alertRepository,
                                 AuditRecorder audit, Clock clock) {
        this.settings = settings;
        this.batches = batches;
        this.orders = orders;
        this.products = products;
        this.suppliers = suppliers;
        this.notifier = notifier;
        this.alerts = alerts;
        this.alertRepository = alertRepository;
        this.audit = audit;
        this.clock = clock;
    }

    // ---------- FR-08: parámetros ----------

    @Override
    @Transactional(readOnly = true)
    public Settings getSettings() {
        return settings.get();
    }

    /**
     * Copia los valores nuevos sobre la fila única de configuración. Solo guarda y audita si algo
     * cambió, y deja en la auditoría cada cambio como "antes -> después".
     */
    @Override
    @Transactional
    public Settings updateSettings(Settings newSettings, Long adminUserId) {
        Settings current = settings.get();
        boolean budgetChanged = current.getWeeklyBudget().compareTo(newSettings.getWeeklyBudget()) != 0;
        List<String> changes = new ArrayList<>();
        if (current.getWeeklyBudget().compareTo(newSettings.getWeeklyBudget()) != 0) {
            changes.add(change("presupuesto semanal", current.getWeeklyBudget(), newSettings.getWeeklyBudget()));
            current.changeWeeklyBudget(newSettings.getWeeklyBudget());
        }
        if (current.getSalesWindowDays() != newSettings.getSalesWindowDays()) {
            changes.add(change("ventana de ventas (días)", current.getSalesWindowDays(), newSettings.getSalesWindowDays()));
            current.changeSalesWindowDays(newSettings.getSalesWindowDays());
        }
        if (current.getReviewPeriodDays() != newSettings.getReviewPeriodDays()) {
            changes.add(change("periodo de revisión (días)", current.getReviewPeriodDays(), newSettings.getReviewPeriodDays()));
            current.changeReviewPeriodDays(newSettings.getReviewPeriodDays());
        }
        if (current.getExpiryReviewHorizonDays() != newSettings.getExpiryReviewHorizonDays()) {
            changes.add(change("horizonte de vencimientos (días)", current.getExpiryReviewHorizonDays(),
                    newSettings.getExpiryReviewHorizonDays()));
            current.changeExpiryReviewHorizonDays(newSettings.getExpiryReviewHorizonDays());
        }
        if (!current.getAdminWhatsappNumber().equals(newSettings.getAdminWhatsappNumber())) {
            changes.add(change("WhatsApp del administrador", current.getAdminWhatsappNumber(),
                    newSettings.getAdminWhatsappNumber()));
            current.changeAdminWhatsappNumber(newSettings.getAdminWhatsappNumber());
        }
        if (changes.isEmpty()) {
            return current;
        }
        Settings saved = settings.save(current);
        audit.record(AuditAction.SETTINGS_CHANGED, "Settings", Settings.SINGLETON_ID,
                String.join("; ", changes), adminUserId);
        if (budgetChanged) {
            reviewDraftsAgainstBudget();
        }
        return saved;
    }

    /**
     * Con un presupuesto nuevo, los borradores se vuelven a mirar: el aplazado que ya cabe deja
     * de estar aplazado, y la alerta "bajo el mínimo sin presupuesto" se cierra si ahora alcanza
     * para llegar al mínimo (o si el pedido ya llega). Si sigue sin alcanzar, la alerta sigue.
     */
    private void reviewDraftsAgainstBudget() {
        BigDecimal remaining = remainingBudget();
        for (PurchaseOrder draft : orders.findByStatus(OrderStatus.DRAFT)) {
            if (draft.getSupplierId() == null) {
                continue;
            }
            if (draft.isDeferredByBudget() && draft.getTotalCost().compareTo(remaining) <= 0) {
                draft.clearBudgetDeferral();
                orders.save(draft);
            }
            BigDecimal minimum = supplierOf(draft).getMinOrderAmount();
            BigDecimal target = minimum == null ? draft.getTotalCost() : minimum.max(draft.getTotalCost());
            if (missingMinimum(draft) == null || target.compareTo(remaining) <= 0) {
                resolveMoqAlerts(draft.getId());
            }
        }
    }

    private static String change(String field, Object before, Object after) {
        return field + ": " + before + " -> " + after;
    }

        // ---------- FR-08: ajuste manual de stock ----------

    @Override
    @Transactional(readOnly = true)
    public List<Batch> batchesOf(Long productId) {
        return batches.findAvailableByProduct(productId, LocalDate.now(clock));
    }

    @Override
    @Transactional
    public void adjustStock(Long productId, Long batchId, int newQuantity, String reason,
                            Long adminUserId) {
        if (reason == null || reason.isBlank()) {
            throw new IllegalArgumentException("El motivo del ajuste es obligatorio");
        }
        if (newQuantity < 0) {
            throw new IllegalArgumentException("La cantidad no puede ser negativa");
        }
        Batch batch = batches.findById(batchId)
                .orElseThrow(() -> new IllegalArgumentException("El lote " + batchId + " no existe"));
        if (!Objects.equals(batch.getProductId(), productId)) {
            throw new IllegalArgumentException("El lote " + batchId + " no es del producto " + productId);
        }
        int before = batch.getQuantityRemaining();
        if (newQuantity == before) {
            return;
        }
        String details = "Lote " + batchId + ": " + before + " -> " + newQuantity;
        if (newQuantity < before) {
            batch.consume(before - newQuantity);
            batches.save(batch);
        } else {
            int room = batch.getQuantityReceived() - before;
            int restored = Math.min(room, newQuantity - before);
            if (restored > 0) {
                batch.restore(restored);
                batches.save(batch);
            }
            int extra = newQuantity - before - restored;
            if (extra > 0) {
                batches.save(new Batch(null, productId, extra, extra, batch.getExpirationDate(),
                        Instant.now(clock), batch.getUnitCost(), null, null, null));
                details += " (" + extra + " en un lote nuevo de ajuste)";
            }
        }
        audit.record(AuditAction.STOCK_ADJUSTED, "Batch", batchId,
                details + ". Motivo: " + reason.trim(), adminUserId);
    }

        // ---------- FR-10: recepción de pedidos (D6) ----------

    @Override
    @Transactional(readOnly = true)
    public List<PurchaseOrder> ordersAwaitingReception() {
        List<PurchaseOrder> result = new ArrayList<>(orders.findByStatus(OrderStatus.SENT));
        result.addAll(orders.findByStatus(OrderStatus.PARTIALLY_RECEIVED));
        return result;
    }

    @Override
    @Transactional(readOnly = true)
    public PurchaseOrder getOrder(Long orderId) {
        return orders.findById(orderId)
                .orElseThrow(() -> new IllegalArgumentException("El pedido " + orderId + " no existe"));
    }

    /**
     * HU-05: por cada línea que llegó crea un lote (con el costo de la línea y el id del pedido),
     * registra la recepción en el pedido y audita ORDER_RECEIVED. Es una sola transacción: si una
     * línea es inválida no se guarda ningún lote ni cambia el pedido.
     */
    @Override
    @Transactional
    public PurchaseOrder confirmReceipt(Long orderId, List<ReceiptLine> lines, Long adminUserId) {
        PurchaseOrder order = getOrder(orderId);
        List<ReceiptLine> arrived = lines.stream().filter(l -> l.quantityReceived() != 0).toList();
        if (arrived.isEmpty()) {
            throw new IllegalArgumentException("No se registró ninguna unidad recibida");
        }
        Instant now = Instant.now(clock);
        LocalDate today = LocalDate.now(clock);
        // 1) Se revisan todas las líneas antes de cambiar nada.
        for (ReceiptLine line : arrived) {
            validate(order, line, today);
        }
        // 2) Todas son válidas: se registra la recepción y se arma un lote por línea.
        List<Batch> newBatches = new ArrayList<>();
        int units = 0;
        for (ReceiptLine line : arrived) {
            order.registerReception(line.productId(), line.quantityReceived(), now);
            newBatches.add(new Batch(null, line.productId(), line.quantityReceived(),
                    line.quantityReceived(), line.expirationDate(), now,
                    lineOf(order, line.productId()).getUnitCost(), null, orderId, null));
            units += line.quantityReceived();
        }
        newBatches.forEach(batches::save);
        PurchaseOrder saved = orders.save(order);
        audit.record(AuditAction.ORDER_RECEIVED, "PurchaseOrder", orderId,
                units + " unidades en " + arrived.size() + " productos; estado " + saved.getStatus()
                        + "; pendientes: " + pendingUnits(saved), adminUserId);
        return saved;
    }

    /** HU-05 esc. 2. No hay acción ORDER_CLOSED: se audita como ORDER_RECEIVED con el detalle. */
    @Override
    @Transactional
    public PurchaseOrder closeOrder(Long orderId, Long adminUserId) {
        PurchaseOrder order = getOrder(orderId);
        int pending = pendingUnits(order);
        order.closeWithPending(Instant.now(clock));
        PurchaseOrder saved = orders.save(order);
        audit.record(AuditAction.ORDER_RECEIVED, "PurchaseOrder", orderId,
                "Pedido cerrado con " + pending + " unidades pendientes que ya no se esperan",
                adminUserId);
        return saved;
    }

    /** Una línea recibida es válida si el producto está en el pedido, la cantidad cabe en lo
     *  pendiente y la fecha de vencimiento existe (si es perecedero) y no ha pasado. */
    private void validate(PurchaseOrder order, ReceiptLine line, LocalDate today) {
        PurchaseOrderLine orderLine = lineOf(order, line.productId());
        Product product = products.findById(line.productId())
                .orElseThrow(() -> new IllegalArgumentException("El producto " + line.productId() + " no existe"));
        if (line.quantityReceived() < 0 || line.quantityReceived() > orderLine.pendingQuantity()) {
            throw new IllegalArgumentException(product.getName() + ": se pueden recibir entre 0 y "
                    + orderLine.pendingQuantity() + " unidades");
        }
        if (product.isPerishable() && line.expirationDate() == null) {
            throw new IllegalArgumentException(product.getName()
                    + " es perecedero: falta la fecha de vencimiento");
        }
        if (line.expirationDate() != null && line.expirationDate().isBefore(today)) {
            throw new IllegalArgumentException(product.getName() + ": la fecha de vencimiento "
                    + line.expirationDate() + " ya pasó");
        }
    }

    private static PurchaseOrderLine lineOf(PurchaseOrder order, Long productId) {
        return order.getLines().stream()
                .filter(l -> l.getProductId().equals(productId))
                .findFirst()
                .orElseThrow(() -> new IllegalArgumentException("El producto " + productId
                        + " no está en el pedido " + order.getId()));
    }

    private static int pendingUnits(PurchaseOrder order) {
        return order.getLines().stream().mapToInt(PurchaseOrderLine::pendingQuantity).sum();
    }

    // ---------- D7 pedidos ----------

    @Override
    @Transactional(readOnly = true)
    public List<PurchaseOrder> allOrders() {
        List<PurchaseOrder> all = new ArrayList<>();
        for (OrderStatus status : OrderStatus.values()) {
            all.addAll(orders.findByStatus(status));
        }
        all.sort(Comparator.comparing(PurchaseOrder::getCreatedAt).reversed());
        return all;
    }

    @Override
    @Transactional
    public PurchaseOrder updateOrderLines(Long orderId, List<OrderLineEdit> edits) {
        PurchaseOrder order = getOrder(orderId);
        for (OrderLineEdit edit : edits) {
            boolean inOrder = order.getLines().stream()
                    .anyMatch(l -> l.getProductId().equals(edit.productId()));
            if (edit.quantityOrdered() == 0) {
                if (inOrder) {
                    order.removeLine(edit.productId());
                }
            } else if (inOrder) {
                order.updateLine(edit.productId(), edit.quantityOrdered(), edit.addedByMoq());
            } else {
                Product product = products.findById(edit.productId())
                        .orElseThrow(() -> new IllegalArgumentException("El producto " + edit.productId() + " no existe"));
                order.addLine(new PurchaseOrderLine(null, orderId, edit.productId(),
                        edit.quantityOrdered(), 0, product.getUnitCost(), edit.addedByMoq()));
            }
        }
        PurchaseOrder saved = orders.save(order);
        // Si con los cambios ya llega al mínimo, la alerta "bajo el mínimo" deja de aplicar.
        if (saved.getSupplierId() != null && missingMinimum(saved) == null) {
            resolveMoqAlerts(orderId);
        }
        return saved;
    }

    @Override
    @Transactional
    public PurchaseOrder approveOrder(Long orderId, Long adminUserId) {
        PurchaseOrder order = getOrder(orderId);
        if (order.getSupplierId() == null) {
            throw new IllegalArgumentException("El pedido " + orderId + " no tiene proveedor: "
                    + "asígnale uno a sus productos y genera los borradores de nuevo");
        }
        // El mínimo del proveedor sí es un tope: si no se llega, no se aprueba directo.
        String minimum = missingMinimum(order);
        if (minimum != null) {
            throw new IllegalStateException("El pedido #" + orderId + " no llega al mínimo de "
                    + supplierOf(order).getName() + " (" + minimum + "): agrega productos con las "
                    + "sugerencias o aplázalo");
        }
        // El presupuesto es una guía, no un tope: el administrador puede aprobar aunque se pase.
        // En ese caso queda dicho en la auditoría y se quita la marca de aplazado.
        boolean overBudget = exceedsBudget(order);
        String detail = order.getLines().size() + " productos por " + Pesos.format(order.getTotalCost());
        if (overBudget) {
            detail += " (fuera del presupuesto: quedaban " + Pesos.format(remainingBudget()) + ")";
            order.continueDespiteBudget(Instant.now(clock));
        } else {
            order.approve(Instant.now(clock));
        }
        PurchaseOrder saved = orders.save(order);
        audit.record(AuditAction.ORDER_APPROVED, "PurchaseOrder", orderId, detail, adminUserId);
        resolveMoqAlerts(orderId);
        return saved;
    }

    /** FR-09: el texto que se le manda al proveedor, con una línea por producto. */
    @Override
    @Transactional(readOnly = true)
    public SupplierMessage buildSupplierMessage(Long orderId) {
        PurchaseOrder order = getOrder(orderId);
        Supplier supplier = supplierOf(order);
        StringBuilder body = new StringBuilder("Hola " + supplier.getName() + ", este es el pedido #"
                + orderId + ":\n");
        for (PurchaseOrderLine line : order.getLines()) {
            String name = products.findById(line.getProductId()).map(Product::getName)
                    .orElse("Producto " + line.getProductId());
            body.append("- ").append(line.getQuantityOrdered()).append(" x ").append(name).append("\n");
        }
        body.append("Total: ").append(Pesos.format(order.getTotalCost())).append("\nGracias.");
        return new SupplierMessage(orderId, supplier.getName(), body.toString());
    }

  
    @Override
    @Transactional
    public PurchaseOrder sendOrder(Long orderId, Long adminUserId) {
        PurchaseOrder order = getOrder(orderId);
        Supplier supplier = supplierOf(order);
        SupplierMessage message = buildSupplierMessage(orderId);
        order.markSent(Instant.now(clock));
        PurchaseOrder saved = orders.save(order);
        NotificationResult result = notifier.send(supplier.getWhatsappNumber(), message.body());
        if (!result.success()) {
            alerts.raise(AlertType.NOTIFICATION_FAILED, "No se pudo enviar el pedido #" + orderId
                    + " a " + supplier.getName() + ": " + result.errorMessage(), "PurchaseOrder", orderId);
        }
        return saved;
    }

    private Supplier supplierOf(PurchaseOrder order) {
        if (order.getSupplierId() == null) {
            throw new IllegalArgumentException("El pedido " + order.getId() + " no tiene proveedor");
        }
        return suppliers.findById(order.getSupplierId())
                .orElseThrow(() -> new IllegalArgumentException("El proveedor " + order.getSupplierId() + " no existe"));
    }

        // ---------- D10: presupuesto en el pedido (HU-02 esc. 2) ----------

    /**
     * Hay que decidir si un borrador quedó fuera del presupuesto (FR-06) o si no llega al
     * mínimo del proveedor y el presupuesto no alcanza para completarlo (alerta de C11).
     */
    @Override
    @Transactional(readOnly = true)
    public boolean needsBudgetDecision(Long orderId) {
        PurchaseOrder order = getOrder(orderId);
        // Sin proveedor no se puede comprar: primero hay que asignárselo a sus productos.
        if (order.getStatus() != OrderStatus.DRAFT || order.getSupplierId() == null) {
            return false;
        }
        return exceedsBudget(order) || !openMoqAlerts(orderId).isEmpty() || missingMinimum(order) != null;
    }

    @Override
    @Transactional(readOnly = true)
    public String minimumShortfall(Long orderId) {
        PurchaseOrder order = getOrder(orderId);
        return order.getStatus() == OrderStatus.DRAFT && order.getSupplierId() != null
                ? missingMinimum(order) : null;
    }

    @Override
    @Transactional(readOnly = true)
    public boolean isBelowMinimum(Long orderId) {
        PurchaseOrder order = getOrder(orderId);
        return order.getStatus() == OrderStatus.DRAFT && order.getSupplierId() != null
                && missingMinimum(order) != null;
    }

    /**
     * Qué le falta al borrador para llegar al pedido mínimo del proveedor (valor o unidades),
     * o null si ya llega o el proveedor no pide mínimo. Se mira en vivo con el total actual.
     */
    private String missingMinimum(PurchaseOrder order) {
        Supplier supplier = supplierOf(order);
        if (supplier.getMinOrderAmount() != null
                && order.getTotalCost().compareTo(supplier.getMinOrderAmount()) < 0) {
            return "mínimo " + Pesos.format(supplier.getMinOrderAmount()) + ", va en "
                    + Pesos.format(order.getTotalCost()) + ", faltan "
                    + Pesos.format(supplier.getMinOrderAmount().subtract(order.getTotalCost()));
        }
        int units = order.getLines().stream().mapToInt(PurchaseOrderLine::getQuantityOrdered).sum();
        if (supplier.getMinOrderUnits() != null && units < supplier.getMinOrderUnits()) {
            return "mínimo " + supplier.getMinOrderUnits() + " unidades, va en " + units + ", faltan "
                    + (supplier.getMinOrderUnits() - units);
        }
        return null;
    }

    @Override
    @Transactional(readOnly = true)
    public boolean isOverBudget(Long orderId) {
        PurchaseOrder order = getOrder(orderId);
        return order.getStatus() == OrderStatus.DRAFT && order.getSupplierId() != null && exceedsBudget(order);
    }

    @Override
    @Transactional(readOnly = true)
    public BigDecimal remainingWeeklyBudget() {
        return remainingBudget();
    }

    /**
     * El presupuesto se mira en vivo, con el total actual del borrador y lo que queda de la
     * semana: lo aprobado o editado después del último análisis también cuenta.
     */
    private boolean exceedsBudget(PurchaseOrder order) {
        return order.getTotalCost().compareTo(remainingBudget()) > 0;
    }

    /** Lo que queda del presupuesto semanal después de lo aprobado desde el lunes. */
    private BigDecimal remainingBudget() {
        return WeeklyBudget.remaining(settings.get().getWeeklyBudget(), orders, clock);
    }

    /** "Continuar con el borrador": se compra igual. El borrador queda aprobado (PurchaseOrder). */
    @Override
    @Transactional
    public PurchaseOrder continueDespiteBudget(Long orderId, Long adminUserId) {
        PurchaseOrder order = getOrder(orderId);
        supplierOf(order);
        // Pasarse del presupuesto se permite; quedar por debajo del mínimo del proveedor, no.
        String minimum = missingMinimum(order);
        if (minimum != null) {
            throw new IllegalStateException("El pedido #" + orderId + " no llega al mínimo de "
                    + supplierOf(order).getName() + " (" + minimum + "): agrega las sugerencias "
                    + "o aplázalo");
        }
        order.continueDespiteBudget(Instant.now(clock));
        PurchaseOrder saved = orders.save(order);
        audit.record(AuditAction.ORDER_APPROVED, "PurchaseOrder", orderId,
                "Continuar con el borrador fuera del presupuesto o bajo el mínimo: "
                        + saved.getLines().size() + " productos por " + Pesos.format(saved.getTotalCost()), adminUserId);
        resolveMoqAlerts(orderId);
        return saved;
    }

    /** "Aplazar al siguiente periodo": sigue en borrador y el próximo análisis lo vuelve a evaluar. */
    @Override
    @Transactional
    public PurchaseOrder deferToNextPeriod(Long orderId, Long adminUserId) {
        PurchaseOrder order = getOrder(orderId);
        order.deferByBudget();
        PurchaseOrder saved = orders.save(order);
        audit.record(AuditAction.ORDER_DEFERRED_BY_BUDGET, "PurchaseOrder", orderId,
                "Aplazado por el administrador al siguiente periodo de pedidos", adminUserId);
        resolveMoqAlerts(orderId);
        return saved;
    }

    private List<Alert> openMoqAlerts(Long orderId) {
        return alertRepository.findUnresolved().stream()
                .filter(a -> a.getType() == AlertType.ORDER_BELOW_MOQ_NO_BUDGET)
                .filter(a -> a.isAbout("PurchaseOrder", orderId))
                .toList();
    }

    /** La decisión ya se tomó: la alerta del pedido sale del inicio. */
    private void resolveMoqAlerts(Long orderId) {
        for (Alert alert : openMoqAlerts(orderId)) {
            alert.resolve();
            alertRepository.save(alert);
        }
    }


    /** cancelar pedidos*/
    @Override
    @Transactional
    public PurchaseOrder cancelOrder(Long orderId, Long adminUserId) {
        PurchaseOrder order = getOrder(orderId);
        OrderStatus before = order.getStatus();
        order.cancel();
        PurchaseOrder saved = orders.save(order);
        audit.record(AuditAction.ORDER_CANCELLED, "PurchaseOrder", orderId,
                "Cancelado en estado " + before + ": " + saved.getLines().size()
                        + " productos por " + Pesos.format(saved.getTotalCost()), adminUserId);
        for (Alert alert : alertRepository.findUnresolved()) {
            if (alert.isAbout("PurchaseOrder", orderId)) {
                alert.resolve();
                alertRepository.save(alert);
            }
        }
        return saved;
    }

        // ---------- borradores por aprobar en el inicio ----------

    @Override
    @Transactional(readOnly = true)
    public List<PendingDraft> pendingDrafts() {
        List<PendingDraft> result = new ArrayList<>();
        List<PurchaseOrder> drafts = new ArrayList<>(orders.findByStatus(OrderStatus.DRAFT));
        drafts.sort(Comparator.comparing(PurchaseOrder::getCreatedAt));
        for (PurchaseOrder draft : drafts) {
            if (draft.getSupplierId() == null) {
                continue;
            }
            result.add(new PendingDraft(draft.getId(), supplierOf(draft).getName(),
                    draft.getLines().size(), draft.getTotalCost(), needsBudgetDecision(draft.getId()),
                    missingMinimum(draft) != null));
        }
        return result;
    }
    
}