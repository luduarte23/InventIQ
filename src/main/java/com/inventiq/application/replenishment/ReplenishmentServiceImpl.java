package com.inventiq.application.replenishment;

import com.inventiq.application.Pesos;
import com.inventiq.application.WeeklyBudget;
import com.inventiq.domain.model.AlertType;
import com.inventiq.domain.model.AuditAction;
import com.inventiq.domain.model.OrderStatus;
import com.inventiq.domain.model.Product;
import com.inventiq.domain.model.PurchaseOrder;
import com.inventiq.domain.model.PurchaseOrderLine;
import com.inventiq.domain.model.Settings;
import com.inventiq.domain.model.Supplier;
import com.inventiq.domain.port.AlertService;
import com.inventiq.domain.port.AuditRecorder;
import com.inventiq.domain.port.BatchRepository;
import com.inventiq.domain.port.ProductRepository;
import com.inventiq.domain.port.PurchaseOrderRepository;
import com.inventiq.domain.port.SaleRepository;
import com.inventiq.domain.port.SettingsRepository;
import com.inventiq.domain.port.SupplierRepository;
import com.inventiq.domain.rules.BudgetAllocation;
import com.inventiq.domain.rules.BudgetCandidate;
import com.inventiq.domain.rules.BudgetPrioritizer;
import com.inventiq.domain.rules.MoqCandidate;
import com.inventiq.domain.rules.MoqCompletion;
import com.inventiq.domain.rules.MoqCompletionResult;
import com.inventiq.domain.rules.ReorderPointCalculator;
import com.inventiq.domain.rules.SalesVelocityCalculator;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.stream.Collectors;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Motor de reabastecimiento. Lee ventas, stock, proveedores y configuración por los puertos,
 * le pide los cálculos a las reglas del dominio y guarda el resultado. Solo orquesta.
 */
@Service
public class ReplenishmentServiceImpl implements ReplenishmentService {

    private final ProductRepository products;
    private final BatchRepository batches;
    private final SaleRepository sales;
    private final SupplierRepository suppliers;
    private final PurchaseOrderRepository orders;
    private final SettingsRepository settings;
    private final AuditRecorder audit;
    private final AlertService alerts;
    private final Clock clock;

    public ReplenishmentServiceImpl(ProductRepository products, BatchRepository batches,
            SaleRepository sales, SupplierRepository suppliers, PurchaseOrderRepository orders,
            SettingsRepository settings, AuditRecorder audit, AlertService alerts, Clock clock) {
        this.products = products;
        this.batches = batches;
        this.sales = sales;
        this.suppliers = suppliers;
        this.orders = orders;
        this.settings = settings;
        this.audit = audit;
        this.alerts = alerts;
        this.clock = clock;
    }

    /** Recalcula el ROP de cada producto activo; guarda y audita solo los que cambiaron. */
    @Override
    @Transactional
    public List<Long> recalculateReorderPoints() {
        Settings config = settings.get();
        Map<Long, Integer> sold = soldInWindow(config);
        Map<Long, Supplier> supplierById = supplierById();
        List<Long> updated = new ArrayList<>();
        for (Product product : products.findAllActive()) {
            Optional<BigDecimal> velocity = velocityOf(product, config, sold);
            int newRop = ReorderPointCalculator.reorderPoint(velocity,
                    leadTimeOf(product, supplierById), product.getSafetyStock());
            int oldRop = product.getReorderPoint();
            if (newRop != oldRop) {
                product.updateReorderPoint(newRop);
                products.save(product);
                audit.record(AuditAction.ROP_RECALCULATED, "Product", product.getId(), "ROP de "
                        + oldRop + " a " + newRop + "; velocidad diaria "
                        + velocity.map(BigDecimal::toPlainString).orElse("sin historial"), null);
                updated.add(product.getId());
            }
        }
        return updated;
    }

    /**
     * Agrupa por proveedor los productos que hay que pedir, con la cantidad sugerida. Los productos
     * sin proveedor van a un pedido "por revisar" con una alerta.
     * <p>
     * Antes de agregar, pone al día los borradores abiertos con los datos actuales: quita los
     * productos que cambiaron de proveedor, se inactivaron o ya no hay que pedir, y recalcula la
     * cantidad y el costo de los demás. Un borrador que queda sin productos se cancela.
     * <p>
     * "Hay que pedir" mira el stock vendible más lo que ya viene en pedidos aprobados o enviados,
     * para no volver a pedir lo que está en camino.
     */
    @Override
    @Transactional
    public List<PurchaseOrder> generateDraftOrders() {
        return syncDrafts(null);
    }

    /**
     * Pone al día los borradores abiertos solo para un producto, apenas se edita en el catálogo
     * (costo, proveedor, stock de seguridad, activo): no hay que esperar al análisis.
     */
    @Override
    @Transactional
    public List<PurchaseOrder> refreshDraftsFor(Long productId) {
        return syncDrafts(Set.of(productId));
    }

    /**
     * Actualiza las líneas de los borradores abiertos y agrega los productos que necesitan pedido.
     * Con 'only' distinto de null solo toca esos productos.
     */
    private List<PurchaseOrder> syncDrafts(Set<Long> only) {
        Settings config = settings.get();
        Map<Long, Integer> sold = soldInWindow(config);
        Map<Long, Supplier> supplierById = supplierById();
        Map<Long, Integer> positionById = stockPosition(LocalDate.now(clock));
        List<Product> active = products.findAllActive();
        Map<Long, Product> activeById = new HashMap<>();
        for (Product product : active) {
            activeById.put(product.getId(), product);
        }

        Map<Long, PurchaseOrder> drafts = new HashMap<>();
        Set<PurchaseOrder> changed = new LinkedHashSet<>();
        List<PurchaseOrderLine> moved = new ArrayList<>();
        for (PurchaseOrder open : orders.findByStatus(OrderStatus.DRAFT)) {
            if (refreshLines(open, only, activeById, positionById, supplierById, config, sold, moved)) {
                changed.add(open);
            }
            drafts.put(open.getSupplierId(), open);
        }

        // Cambió de proveedor: la línea pasa al borrador del nuevo con la misma cantidad.
        for (PurchaseOrderLine line : moved) {
            Product product = activeById.get(line.getProductId());
            PurchaseOrder draft = drafts.computeIfAbsent(product.getSupplierId(),
                    supplierId -> PurchaseOrder.draft(supplierId, Instant.now(clock)));
            if (!hasLine(draft, product.getId())) {
                draft.addLine(new PurchaseOrderLine(null, draft.getId(), product.getId(),
                        line.getQuantityOrdered(), 0, product.getUnitCost(), line.isAddedByMoq()));
                changed.add(draft);
            }
        }

        for (Product product : active) {
            if (only != null && !only.contains(product.getId())) {
                continue;
            }
            int position = positionById.getOrDefault(product.getId(), 0);
            PurchaseOrder draft = drafts.computeIfAbsent(product.getSupplierId(),
                    supplierId -> PurchaseOrder.draft(supplierId, Instant.now(clock)));
            if (!product.needsReorder(position) || hasLine(draft, product.getId())) {
                continue;
            }
            int quantity = ReorderPointCalculator.suggestedQuantity(velocityOf(product, config, sold),
                    leadTimeOf(product, supplierById), config.getReviewPeriodDays(),
                    product.getSafetyStock(), position);
            draft.addLine(new PurchaseOrderLine(null, draft.getId(), product.getId(), quantity, 0,
                    product.getUnitCost(), false));
            changed.add(draft);
            if (!product.hasSupplier()) {
                alerts.raise(AlertType.PRODUCT_WITHOUT_SUPPLIER, product.getName()
                        + " necesita pedido pero no tiene proveedor", "Product", product.getId());
            }
        }
        List<PurchaseOrder> saved = new ArrayList<>();
        for (PurchaseOrder draft : changed) {
            if (draft.getLines().isEmpty()) {
                cancelEmptyDraft(draft);
                continue;
            }
            PurchaseOrder order = orders.save(draft);
            audit.record(AuditAction.DRAFT_ORDER_CREATED, "PurchaseOrder", order.getId(),
                    order.getLines().size() + " productos, total " + Pesos.format(order.getTotalCost()), null);
            saved.add(order);
        }
        return saved;
    }

    /**
     * Pone al día las líneas de un borrador abierto. Devuelve true si cambió algo.
     * Las líneas que el administrador agregó para llegar al mínimo conservan su cantidad;
     * solo se actualiza su costo.
     */
    private boolean refreshLines(PurchaseOrder draft, Set<Long> only, Map<Long, Product> activeById,
                                 Map<Long, Integer> positionById, Map<Long, Supplier> supplierById,
                                 Settings config, Map<Long, Integer> sold, List<PurchaseOrderLine> moved) {
        boolean changed = false;
        for (PurchaseOrderLine line : List.copyOf(draft.getLines())) {
            if (only != null && !only.contains(line.getProductId())) {
                continue;
            }
            Product product = activeById.get(line.getProductId());
            // Inactivo: sale del borrador. De otro proveedor: pasa al borrador de su proveedor.
            if (product == null || !Objects.equals(product.getSupplierId(), draft.getSupplierId())) {
                draft.removeLine(line.getProductId());
                if (product != null) {
                    moved.add(line);
                }
                changed = true;
                continue;
            }
            int quantity = line.getQuantityOrdered();
            if (!line.isAddedByMoq()) {
                int position = positionById.getOrDefault(product.getId(), 0);
                if (!product.needsReorder(position)) {
                    draft.removeLine(line.getProductId());
                    changed = true;
                    continue;
                }
                quantity = ReorderPointCalculator.suggestedQuantity(velocityOf(product, config, sold),
                        leadTimeOf(product, supplierById), config.getReviewPeriodDays(),
                        product.getSafetyStock(), position);
            }
            if (quantity != line.getQuantityOrdered()
                    || product.getUnitCost().compareTo(line.getUnitCost()) != 0) {
                draft.removeLine(line.getProductId());
                draft.addLine(new PurchaseOrderLine(null, draft.getId(), product.getId(), quantity, 0,
                        product.getUnitCost(), line.isAddedByMoq()));
                changed = true;
            }
        }
        return changed;
    }

    /** Un borrador que se quedó sin productos ya no sirve: se cancela y queda en la auditoría. */
    private void cancelEmptyDraft(PurchaseOrder draft) {
        if (draft.getId() == null) {
            return;
        }
        draft.cancel();
        orders.save(draft);
        audit.record(AuditAction.ORDER_CANCELLED, "PurchaseOrder", draft.getId(),
                "Sin productos por pedir: sus productos cambiaron de proveedor, se desactivaron o ya tienen stock", null);
    }

    private static boolean hasLine(PurchaseOrder order, Long productId) {
        return order.getLines().stream().anyMatch(line -> line.getProductId().equals(productId));
    }

    /**
     * Stock vendible más lo que falta por llegar de pedidos aprobados, enviados o recibidos en
     * parte. Es lo que se compara con el punto de reorden.
     */
    private Map<Long, Integer> stockPosition(LocalDate today) {
        Map<Long, Integer> position = new HashMap<>(batches.availableStockByProduct(today));
        for (OrderStatus status : List.of(OrderStatus.APPROVED, OrderStatus.SENT,
                OrderStatus.PARTIALLY_RECEIVED)) {
            for (PurchaseOrder order : orders.findByStatus(status)) {
                for (PurchaseOrderLine line : order.getLines()) {
                    position.merge(line.getProductId(), line.pendingQuantity(), Integer::sum);
                }
            }
        }
        return position;
    }

    /**
     * Sugiere productos del mismo proveedor para llegar a su pedido mínimo. Solo sugiere: para
     * aceptarlos, la pantalla edita las líneas del pedido. Si el presupuesto semanal no alcanza,
     * no sugiere nada y deja una alerta para que el administrador decida (una sola mientras siga
     * abierta).
     * <p>
     * La pantalla del pedido lo llama cada vez que se abre, así que no escribe en la auditoría:
     * la sugerencia queda registrada una sola vez, cuando el análisis crea o amplía el borrador.
     */
    @Override
    @Transactional
    public List<OrderLineSuggestion> suggestMoqCompletion(Long orderId) {
        return moqCompletion(findOrder(orderId), false);
    }

    /** Sin tope de presupuesto para calcular las sugerencias (el tope se mira aparte). */
    private static final BigDecimal NO_LIMIT = new BigDecimal("1000000000000");

    private List<OrderLineSuggestion> moqCompletion(PurchaseOrder order, boolean recordInAudit) {
        Long orderId = order.getId();
        Optional<Supplier> supplier = order.getSupplierId() == null ? Optional.empty()
                : suppliers.findById(order.getSupplierId());
        // Sin proveedor o sin pedido mínimo no hay nada que completar.
        if (supplier.isEmpty() || !supplier.get().hasMinimumOrder()) {
            return List.of();
        }
        Settings config = settings.get();
        Map<Long, Integer> sold = soldInWindow(config);
        List<MoqCandidate> candidates = new ArrayList<>();
        Map<Long, BigDecimal> velocityById = new HashMap<>();
        for (Product product : products.findAllActive()) {
            Optional<BigDecimal> velocity = velocityOf(product, config, sold);
            boolean inOrder = order.getLines().stream()
                    .anyMatch(line -> line.getProductId().equals(product.getId()));
            if (supplier.get().getId().equals(product.getSupplierId()) && !inOrder && velocity.isPresent()) {
                candidates.add(new MoqCandidate(product.getId(), velocity.get(), product.getUnitCost()));
                velocityById.put(product.getId(), velocity.get());
            }
        }
        int orderUnits = order.getLines().stream().mapToInt(PurchaseOrderLine::getQuantityOrdered).sum();
        // El presupuesto es una guía: las sugerencias salen aunque completar el pedido se pase de
        // lo que queda de la semana. En ese caso, además, queda la alerta en el inicio.
        MoqCompletionResult result = new MoqCompletion().complete(supplier.get(), order.getTotalCost(),
                orderUnits, candidates, config.getReviewPeriodDays(), NO_LIMIT);
        BigDecimal remaining = WeeklyBudget.remaining(config.getWeeklyBudget(), orders, clock);
        if (order.getTotalCost().add(result.extraCost()).compareTo(remaining) > 0) {
            alerts.raise(AlertType.ORDER_BELOW_MOQ_NO_BUDGET, "El pedido a " + supplier.get().getName()
                    + " no llega al mínimo y el presupuesto no alcanza", "PurchaseOrder", orderId);
        }
        if (recordInAudit && !result.suggestions().isEmpty()) {
            audit.record(AuditAction.MOQ_SUGGESTION_MADE, "PurchaseOrder", orderId,
                    result.suggestions().size() + " productos sugeridos por " + Pesos.format(result.extraCost()), null);
        }
        List<OrderLineSuggestion> suggestions = new ArrayList<>(result.suggestions().stream()
                .map(s -> new OrderLineSuggestion(s.productId(), s.quantity(), s.lineCost(),
                        "Se vende " + velocityById.get(s.productId()).toPlainString()
                                + " por día; ayuda a llegar al pedido mínimo")).toList());
        topUpToMinimum(order, supplier.get(), config, sold, suggestions);
        return suggestions;
    }

    /**
     * Las sugerencias no piden más de lo que se vende en el periodo de revisión. Si con todas
     * todavía no se llega al mínimo (por ejemplo, el proveedor tiene pocos productos), se sube
     * la cantidad del producto que más se vende hasta llegar justo al mínimo.
     */
    private void topUpToMinimum(PurchaseOrder order, Supplier supplier, Settings config,
                                Map<Long, Integer> sold, List<OrderLineSuggestion> suggestions) {
        BigDecimal total = order.getTotalCost();
        int units = order.getLines().stream().mapToInt(PurchaseOrderLine::getQuantityOrdered).sum();
        for (OrderLineSuggestion s : suggestions) {
            total = total.add(s.lineCost());
            units += s.suggestedQuantity();
        }
        BigDecimal missingAmount = supplier.getMinOrderAmount() == null ? BigDecimal.ZERO
                : supplier.getMinOrderAmount().subtract(total);
        int missingUnits = supplier.getMinOrderUnits() == null ? 0 : supplier.getMinOrderUnits() - units;
        if (missingAmount.signum() <= 0 && missingUnits <= 0) {
            return;
        }
        // El producto del proveedor que más se vende (en el pedido, sugerido o no).
        Product best = null;
        BigDecimal bestVelocity = BigDecimal.valueOf(-1);
        for (Product product : products.findAllActive()) {
            if (!supplier.getId().equals(product.getSupplierId()) || product.getUnitCost().signum() <= 0) {
                continue;
            }
            BigDecimal velocity = velocityOf(product, config, sold).orElse(BigDecimal.ZERO);
            if (velocity.compareTo(bestVelocity) > 0) {
                best = product;
                bestVelocity = velocity;
            }
        }
        if (best == null) {
            return;
        }
        int extra = Math.max(missingUnits, missingAmount.signum() <= 0 ? 0
                : missingAmount.divide(best.getUnitCost(), 0, RoundingMode.CEILING).intValue());
        Long productId = best.getId();
        int current = order.getLines().stream().filter(l -> l.getProductId().equals(productId))
                .mapToInt(PurchaseOrderLine::getQuantityOrdered).sum();
        OrderLineSuggestion previous = suggestions.stream().filter(s -> s.productId().equals(productId))
                .findFirst().orElse(null);
        if (previous != null) {
            suggestions.remove(previous);
            current += previous.suggestedQuantity();
        }
        BigDecimal extraCost = previous == null ? BigDecimal.ZERO : previous.lineCost();
        extraCost = extraCost.add(best.getUnitCost().multiply(BigDecimal.valueOf(extra)))
                .setScale(2, RoundingMode.HALF_UP);
        // Para un producto que ya está en el pedido, la cantidad sugerida es la nueva cantidad
        // de su línea; el costo es solo lo que se agrega.
        int quantity = previous == null && current == 0 ? extra : current + extra;
        suggestions.add(new OrderLineSuggestion(productId, quantity, extraCost,
                "Es el que más se vende; con " + quantity + " unidades el pedido llega al mínimo"));
    }

    /**
     * Si los borradores cuestan más que el presupuesto, aprueba primero los que más ganancia
     * dejan por día y marca los demás como aplazados por presupuesto.
     */
    @Override
    @Transactional
    public BudgetResult prioritizeUnderBudget(List<Long> draftOrderIds, BigDecimal availableBudget) {
        Settings config = settings.get();
        Map<Long, Integer> sold = soldInWindow(config);
        List<BudgetCandidate> candidates = new ArrayList<>();
        for (Long id : draftOrderIds) {
            PurchaseOrder order = findOrder(id);
            BigDecimal dailyProfit = BigDecimal.ZERO;
            for (PurchaseOrderLine line : order.getLines()) {
                Product product = products.findById(line.getProductId()).orElseThrow();
                dailyProfit = dailyProfit.add(BudgetPrioritizer.dailyProfit(product.getSalePrice(),
                        line.getUnitCost(), velocityOf(product, config, sold).orElse(BigDecimal.ZERO)));
            }
            candidates.add(new BudgetCandidate(id, order.getTotalCost(), dailyProfit));
        }
        BudgetAllocation allocation = new BudgetPrioritizer().prioritize(candidates, availableBudget);
        for (Long id : allocation.deferredOrderIds()) {
            PurchaseOrder order = findOrder(id);
            order.deferByBudget();
            orders.save(order);
            audit.record(AuditAction.ORDER_DEFERRED_BY_BUDGET, "PurchaseOrder", id,
                    "No cabe en lo que queda del presupuesto: " + Pesos.format(availableBudget), null);
        }
        for (Long id : allocation.fundedOrderIds()) {
            PurchaseOrder order = findOrder(id);
            order.clearBudgetDeferral();
            orders.save(order);
        }
        return new BudgetResult(allocation.fundedOrderIds(), allocation.deferredOrderIds(),
                allocation.totalFunded());
    }

    /**
     * Los tres pasos en una sola transacción. Todos los borradores abiertos compiten por el
     * presupuesto, no solo los de hoy: si no caben, los menos rentables quedan aplazados.
     * De cada borrador creado o ampliado deja en la auditoría la sugerencia para llegar al
     * pedido mínimo, o la alerta si el presupuesto no alcanza para completarlo.
     */
    @Override
    @Transactional
    public ReplenishmentSummary runReplenishmentAnalysis() {
        int updated = recalculateReorderPoints().size();
        List<PurchaseOrder> drafts = generateDraftOrders();
        for (PurchaseOrder draft : drafts) {
            moqCompletion(draft, true);
        }
        List<Long> openDrafts = orders.findByStatus(OrderStatus.DRAFT).stream()
                .map(PurchaseOrder::getId).toList();
        // Solo compite lo que queda de la semana: lo ya aprobado desde el lunes no se vuelve a repartir.
        BudgetResult budget = prioritizeUnderBudget(openDrafts,
                WeeklyBudget.remaining(settings.get().getWeeklyBudget(), orders, clock));
        return new ReplenishmentSummary(updated, drafts, budget);
    }

    /** Stock, velocidad, ROP y cantidad sugerida de cada producto; primero los que hay que pedir. */
    @Override
    @Transactional(readOnly = true)
    public List<ReorderStatus> reorderOverview() {
        Settings config = settings.get();
        Map<Long, Integer> sold = soldInWindow(config);
        Map<Long, Supplier> supplierById = supplierById();
        LocalDate today = LocalDate.now(clock);
        Map<Long, Integer> stockById = batches.availableStockByProduct(today);
        Map<Long, Integer> positionById = stockPosition(today);
        List<ReorderStatus> rows = new ArrayList<>();
        for (Product product : products.findAllActive()) {
            int stock = stockById.getOrDefault(product.getId(), 0);
            int position = positionById.getOrDefault(product.getId(), 0);
            Optional<BigDecimal> velocity = velocityOf(product, config, sold);
            boolean needsReorder = product.needsReorder(position);
            int quantity = needsReorder ? ReorderPointCalculator.suggestedQuantity(velocity,
                    leadTimeOf(product, supplierById), config.getReviewPeriodDays(),
                    product.getSafetyStock(), position) : 0;
            Supplier supplier = supplierById.get(product.getSupplierId());
            rows.add(new ReorderStatus(product.getId(), product.getBarcode(), product.getName(),
                    supplier == null ? "Sin proveedor" : supplier.getName(), stock,
                    velocity.orElse(null), product.getReorderPoint(), needsReorder, quantity));
        }
        rows.sort(Comparator.comparing(ReorderStatus::needsReorder).reversed()
                .thenComparing(ReorderStatus::name));
        return rows;
    }

    private PurchaseOrder findOrder(Long id) {
        return orders.findById(id)
                .orElseThrow(() -> new IllegalArgumentException("El pedido " + id + " no existe"));
    }

    /**
     * Unidades vendidas por producto en la ventana de la configuración (solo ventas cerradas).
     * Es una sola consulta para todos los productos: con una por producto, 1.000 productos
     * pasaban de la meta de 1,5 segundos.
     */
    private Map<Long, Integer> soldInWindow(Settings config) {
        return sales.unitsSoldSinceByProduct(
                Instant.now(clock).minus(config.getSalesWindowDays(), ChronoUnit.DAYS));
    }

    /** Unidades por día del producto; vacío si no vendió nada en la ventana. */
    private static Optional<BigDecimal> velocityOf(Product product, Settings config,
                                                   Map<Long, Integer> sold) {
        return SalesVelocityCalculator.unitsPerDay(sold.getOrDefault(product.getId(), 0),
                config.getSalesWindowDays());
    }

    /** Días que tarda el proveedor; sin proveedor no se conoce el plazo y se toma 0. */
    private static int leadTimeOf(Product product, Map<Long, Supplier> supplierById) {
        Supplier supplier = product.hasSupplier() ? supplierById.get(product.getSupplierId()) : null;
        return supplier == null ? 0 : supplier.getLeadTimeDays();
    }

    private Map<Long, Supplier> supplierById() {
        return suppliers.findAllActive().stream().collect(Collectors.toMap(Supplier::getId, s -> s));
    }
}
