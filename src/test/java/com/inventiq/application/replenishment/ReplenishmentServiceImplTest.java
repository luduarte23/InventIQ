package com.inventiq.application.replenishment;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.inventiq.application.purchasing.DatabaseAlertService;
import com.inventiq.application.purchasing.DatabaseAuditRecorder;
import com.inventiq.domain.model.AlertType;
import com.inventiq.domain.model.AuditAction;
import com.inventiq.domain.model.Batch;
import com.inventiq.domain.model.OrderStatus;
import com.inventiq.domain.model.Product;
import com.inventiq.domain.model.PurchaseOrder;
import com.inventiq.domain.model.PurchaseOrderLine;
import com.inventiq.domain.model.Sale;
import com.inventiq.domain.model.SaleItem;
import com.inventiq.domain.model.Settings;
import com.inventiq.domain.model.Supplier;
import com.inventiq.fakes.InMemoryAlertRepository;
import com.inventiq.fakes.InMemoryAuditLogRepository;
import com.inventiq.fakes.InMemoryBatchRepository;
import com.inventiq.fakes.InMemoryProductRepository;
import com.inventiq.fakes.InMemoryPurchaseOrderRepository;
import com.inventiq.fakes.InMemorySaleRepository;
import com.inventiq.fakes.InMemorySettingsRepository;
import com.inventiq.fakes.InMemorySupplierRepository;
import java.math.BigDecimal;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneId;
import java.time.temporal.ChronoUnit;
import java.util.List;
import org.junit.jupiter.api.Test;

/** Pruebas del motor de reabastecimiento con repositorios falsos: sin Spring ni base de datos. */
class ReplenishmentServiceImplTest {

    private static final Instant NOW = Instant.parse("2026-11-14T15:00:00Z");
    private static final Clock CLOCK = Clock.fixed(NOW, ZoneId.of("America/Bogota"));

    private final InMemoryProductRepository products = new InMemoryProductRepository();
    private final InMemorySaleRepository sales = new InMemorySaleRepository();
    private final InMemorySupplierRepository suppliers = new InMemorySupplierRepository();
    private final InMemoryBatchRepository batches = new InMemoryBatchRepository();
    private final InMemoryPurchaseOrderRepository orders = new InMemoryPurchaseOrderRepository();
    private final InMemoryAuditLogRepository auditLogs = new InMemoryAuditLogRepository();
    private final InMemoryAlertRepository alerts = new InMemoryAlertRepository();
    // Presupuesto de 500.000, ventana de 30 días y revisión cada 7 (valores por defecto).
    private final InMemorySettingsRepository settings = new InMemorySettingsRepository(
            Settings.withDefaults(new BigDecimal("500000"), "+573001234567"));
    private final ReplenishmentServiceImpl service = new ReplenishmentServiceImpl(products, batches,
            sales, suppliers, orders, settings, new DatabaseAuditRecorder(auditLogs, CLOCK),
            new DatabaseAlertService(alerts, CLOCK), CLOCK);

    {
        // El proveedor 1 entrega en 3 días y el 2 en 2 días.
        suppliers.add(new Supplier(1L, "Alpina", "+573005550001", 3, null, null, true));
        suppliers.add(new Supplier(2L, "Postobón", "+573005550003", 2, null, null, true));
    }

    @Test
    void theReorderPointComesFromTheLastThirtyDaysOfSales() {
        // 2 por día durante 30 días, proveedor de 3 días, stock de seguridad 4: ROP 10.
        products.save(product(1L, 1L, 4));
        sell(1L, 2, 1, 30);

        assertEquals(List.of(1L), service.recalculateReorderPoints());
        assertEquals(10, products.findById(1L).get().getReorderPoint());
        assertEquals(AuditAction.ROP_RECALCULATED, auditLogs.all().get(0).action());
    }

    @Test
    void salesOlderThanTheWindowDoNotCount() {
        // Solo vendió hace 40 días: sin historial, el ROP es el stock de seguridad.
        products.save(product(1L, 1L, 4));
        sell(1L, 5, 40, 40);

        service.recalculateReorderPoints();

        assertEquals(4, products.findById(1L).get().getReorderPoint());
    }

    @Test
    void withoutSupplierTheLeadTimeIsZero() {
        products.save(product(2L, null, 3));
        sell(2L, 2, 1, 30);

        service.recalculateReorderPoints();

        assertEquals(3, products.findById(2L).get().getReorderPoint());
    }

    @Test
    void productsWhoseReorderPointDidNotChangeAreNotSavedAgain() {
        products.save(product(1L, 1L, 4));
        sell(1L, 2, 1, 30);
        service.recalculateReorderPoints();

        assertTrue(service.recalculateReorderPoints().isEmpty());
        assertEquals(1, auditLogs.all().size());
    }

    @Test
    void oneDraftPerSupplierWithTheProductsAtOrBelowTheirReorderPoint() {
        // 4 productos del proveedor 1 y 2 del 2 en su ROP o por debajo; uno más sí tiene stock.
        for (long id = 1; id <= 6; id++) {
            products.save(productWithStock(id, id <= 4 ? 1L : 2L, 10, 5));
        }
        products.save(productWithStock(7L, 1L, 10, 30));

        List<PurchaseOrder> drafts = service.generateDraftOrders();

        assertEquals(2, drafts.size());
        assertEquals(4, drafts.get(0).getLines().size());
        assertEquals(2, drafts.get(1).getLines().size());
        // Sin historial se pide lo que falta para el stock de seguridad: 4 - 5 da el mínimo, 1.
        // Dos productos de 1 unidad a 2.300 cada uno: 4.600.
        assertEquals(new BigDecimal("4600.00"), drafts.get(1).getTotalCost());
    }

    @Test
    void productsWithoutSupplierGoToAnOrderToReviewWithAnAlert() {
        products.save(productWithStock(1L, null, 10, 2));

        PurchaseOrder draft = service.generateDraftOrders().get(0);

        assertTrue(draft.isNeedsReview());
        assertEquals(AlertType.PRODUCT_WITHOUT_SUPPLIER, alerts.findUnresolved().get(0).getType());
    }

    @Test
    void runningItAgainDoesNotDuplicateTheOpenDrafts() {
        products.save(productWithStock(1L, 1L, 10, 5));
        service.generateDraftOrders();

        assertTrue(service.generateDraftOrders().isEmpty());
        assertEquals(1, orders.findByStatus(OrderStatus.DRAFT).size());
    }

    @Test
    void itSuggestsFastSellingProductsToReachTheSupplierMinimum() {
        // El proveedor 3 pide 500.000; el borrador va en 400.000 y el producto 2 vende 3 por día.
        suppliers.add(new Supplier(3L, "Nutresa", "+573005550002", 3, new BigDecimal("500000"), null, true));
        products.save(product(2L, 3L, 0));
        sell(2L, 3, 1, 30);
        PurchaseOrder draft = draft(3L, 1L, 160, "2500");

        List<OrderLineSuggestion> suggestions = service.suggestMoqCompletion(draft.getId());

        // Faltan 100.000 y el producto 2 cuesta 2.300: la regla sugiere 21 (3 por día x 7) y,
        // como con eso no llega, se sube hasta 44 unidades (101.200) para alcanzar el mínimo.
        assertEquals(1, suggestions.size());
        assertEquals(44, suggestions.get(0).suggestedQuantity());
    }

    @Test
    void ifEveryProductIsAlreadyInTheOrderItRaisesTheFastestOneToReachTheMinimum() {
        // Como Café Premium: pide 600.000, solo tiene 2 productos y ambos ya están en el pedido.
        suppliers.add(new Supplier(6L, "Café", "+573005550006", 3, new BigDecimal("600000"), null, true));
        products.save(new Product(60L, "6001", "Café de origen", new BigDecimal("32000"),
                new BigDecimal("24950"), false, 6L, 2, 0, true, 0L));
        products.save(new Product(61L, "6002", "Café molido", new BigDecimal("18000"),
                new BigDecimal("14050"), false, 6L, 2, 0, true, 0L));
        sell(61L, 3, 1, 30);
        PurchaseOrder draft = orders.save(new PurchaseOrder(null, 6L, OrderStatus.DRAFT, false, false, NOW,
                null, null, null, List.of(
                        new PurchaseOrderLine(null, null, 60L, 10, 0, new BigDecimal("24950"), false),
                        new PurchaseOrderLine(null, null, 61L, 21, 0, new BigDecimal("14050"), true))));

        List<OrderLineSuggestion> suggestions = service.suggestMoqCompletion(draft.getId());

        // Va en 544.550 y faltan 55.450: 4 molidos más (56.200). La línea queda en 25.
        assertEquals(1, suggestions.size());
        assertEquals(61L, suggestions.get(0).productId());
        assertEquals(25, suggestions.get(0).suggestedQuantity());
        assertEquals(0, new BigDecimal("56200").compareTo(suggestions.get(0).lineCost()));
    }

    @Test
    void withoutBudgetToReachTheMinimumItStillSuggestsAndRaisesAnAlert() {
        suppliers.add(new Supplier(3L, "Nutresa", "+573005550002", 3, new BigDecimal("500000"), null, true));
        products.save(product(2L, 3L, 0));
        sell(2L, 3, 1, 30);
        settings.save(Settings.withDefaults(new BigDecimal("400000"), "+573001234567"));
        PurchaseOrder draft = draft(3L, 1L, 160, "2500");

        // El presupuesto es una guía: sugiere igual y avisa que completarlo se pasa.
        assertFalse(service.suggestMoqCompletion(draft.getId()).isEmpty());
        assertEquals(AlertType.ORDER_BELOW_MOQ_NO_BUDGET, alerts.findUnresolved().get(0).getType());
    }

    @Test
    void openingTheOrderAgainDoesNotRepeatTheSuggestionInTheAudit() {
        // Las sugerencias se calculan cada vez que se abre el pedido, pero no son una decisión
        // nueva: la auditoría no debe crecer con cada visita.
        suppliers.add(new Supplier(3L, "Nutresa", "+573005550002", 3, new BigDecimal("500000"), null, true));
        products.save(product(2L, 3L, 0));
        sell(2L, 3, 1, 30);
        PurchaseOrder draft = draft(3L, 1L, 160, "2500");

        service.suggestMoqCompletion(draft.getId());
        service.suggestMoqCompletion(draft.getId());

        assertEquals(0, moqSuggestionsInTheAudit());
    }

    @Test
    void theAnalysisRecordsTheSuggestionOnceForEachNewDraft() {
        // El proveedor 3 pide 500.000. El producto 1 está bajo su ROP y el 2 vende 3 por día:
        // el análisis crea el borrador y deja una sola entrada con la sugerencia del mínimo.
        suppliers.add(new Supplier(3L, "Nutresa", "+573005550002", 3, new BigDecimal("500000"), null, true));
        products.save(productWithStock(1L, 3L, 10, 5));
        products.save(productWithStock(2L, 3L, 0, 200));
        sell(1L, 2, 1, 30);
        sell(2L, 3, 1, 30);

        PurchaseOrder draft = service.runReplenishmentAnalysis().drafts().get(0);
        service.suggestMoqCompletion(draft.getId());

        assertEquals(1, moqSuggestionsInTheAudit());
    }

    @Test
    void aSupplierWithoutMinimumGetsNoSuggestions() {
        products.save(product(2L, 1L, 0));
        sell(2L, 3, 1, 30);
        PurchaseOrder draft = draft(1L, 1L, 10, "2500");

        assertTrue(service.suggestMoqCompletion(draft.getId()).isEmpty());
    }

    private long moqSuggestionsInTheAudit() {
        return auditLogs.all().stream().filter(e -> e.action() == AuditAction.MOQ_SUGGESTION_MADE).count();
    }

    @Test
    void underBudgetTheMostProfitableDraftGoesFirstAndTheOtherIsDeferred() {
        // Dos borradores de 230.000 y presupuesto de 300.000: solo cabe uno. Gana el del
        // producto 2, que se vende 5 por día con margen de 700; el producto 1 no se vende.
        products.save(product(1L, 1L, 0));
        products.save(product(2L, 2L, 0));
        sell(2L, 5, 1, 30);
        PurchaseOrder slow = draft(1L, 1L, 100, "2300");
        PurchaseOrder fast = draft(2L, 2L, 100, "2300");

        BudgetResult result = service.prioritizeUnderBudget(List.of(slow.getId(), fast.getId()),
                new BigDecimal("300000"));

        assertEquals(List.of(fast.getId()), result.fundedOrderIds());
        assertTrue(orders.findById(slow.getId()).get().isDeferredByBudget());
    }

    @Test
    void theOverviewShowsFirstTheProductsThatNeedAnOrder() {
        // El producto 7 tiene stock de sobra; el 8 está por debajo de su ROP y vende 2 por día.
        products.save(productWithStock(7L, 1L, 10, 30));
        products.save(productWithStock(8L, 1L, 10, 5));
        sell(8L, 2, 1, 30);

        List<ReorderStatus> rows = service.reorderOverview();

        ReorderStatus first = rows.get(0);
        assertEquals(8L, first.productId());
        assertTrue(first.needsReorder());
        assertEquals(new BigDecimal("2.0000"), first.unitsPerDay());
        // 2 por día x (3 + 7) días + 4 de seguridad - 5 que hay = 19.
        assertEquals(19, first.suggestedQuantity());
        assertEquals(0, rows.get(1).suggestedQuantity());
    }

    @Test
    void theAnalysisRecalculatesGeneratesAndDefersWhatDoesNotFitTheBudget() {
        // Dos productos que venden 2 por día, uno por proveedor, con ROP aún sin calcular (0):
        // el análisis los deja en 10 y 8 y arma borradores de 43.700 y 39.100.
        products.save(productWithStock(1L, 1L, 0, 5));
        products.save(productWithStock(2L, 2L, 0, 5));
        sell(1L, 2, 1, 30);
        sell(2L, 2, 1, 30);
        // Con 50.000 de presupuesto solo cabe uno.
        settings.save(Settings.withDefaults(new BigDecimal("50000"), "+573001234567"));

        ReplenishmentSummary summary = service.runReplenishmentAnalysis();

        assertEquals(2, summary.updatedReorderPoints());
        assertEquals(2, summary.drafts().size());
        assertEquals(1, summary.budget().fundedOrderIds().size());
        Long deferred = summary.budget().deferredOrderIds().get(0);
        assertTrue(orders.findById(deferred).get().isDeferredByBudget());
    }

    @Test
    void ifEverythingFitsNothingIsDeferred() {
        products.save(productWithStock(1L, 1L, 10, 5));
        sell(1L, 2, 1, 30);

        ReplenishmentSummary summary = service.runReplenishmentAnalysis();

        assertTrue(summary.budget().deferredOrderIds().isEmpty());
        assertTrue(summary.describe().contains("entran 1 pedidos"));
    }

    // ---------- Borradores que se actualizan (bugs del 13 dic) ----------

    @Test
    void changingTheSupplierMovesTheProductToTheDraftOfTheNewSupplier() {
        products.save(productWithStock(1L, 1L, 10, 5));
        Long oldDraft = service.generateDraftOrders().get(0).getId();
        Product moved = products.findById(1L).get();
        moved.assignSupplier(2L);
        products.save(moved);

        service.generateDraftOrders();

        // El borrador viejo quedó vacío y se cancela; el producto está en el del proveedor 2.
        assertEquals(OrderStatus.CANCELLED, orders.findById(oldDraft).get().getStatus());
        List<PurchaseOrder> open = orders.findByStatus(OrderStatus.DRAFT);
        assertEquals(1, open.size());
        assertEquals(2L, open.get(0).getSupplierId());
        assertEquals(1L, open.get(0).getLines().get(0).getProductId());
    }

    @Test
    void assigningASupplierTakesTheProductOutOfTheOrderToReview() {
        products.save(productWithStock(1L, null, 10, 5));
        PurchaseOrder toReview = service.generateDraftOrders().get(0);
        Product assigned = products.findById(1L).get();
        assigned.assignSupplier(1L);
        products.save(assigned);

        service.generateDraftOrders();

        assertEquals(OrderStatus.CANCELLED, orders.findById(toReview.getId()).get().getStatus());
        assertEquals(1L, orders.findByStatus(OrderStatus.DRAFT).get(0).getSupplierId());
    }

    @Test
    void aNewCostOrSafetyStockUpdatesTheLineOfTheOpenDraft() {
        products.save(productWithStock(1L, 1L, 10, 5));
        Long draftId = service.generateDraftOrders().get(0).getId();
        Product changed = products.findById(1L).get();
        changed.changePrices(new BigDecimal("3500"), new BigDecimal("2500"));
        // Sin historial se pide hasta el stock de seguridad: con 10 y 5 en stock, faltan 5.
        changed.changeSafetyStock(10);
        products.save(changed);

        service.generateDraftOrders();

        PurchaseOrderLine line = orders.findById(draftId).get().getLines().get(0);
        assertEquals(new BigDecimal("2500"), line.getUnitCost());
        assertEquals(5, line.getQuantityOrdered());
    }

    @Test
    void aProductThatNoLongerNeedsAnOrderLeavesTheDraft() {
        products.save(productWithStock(1L, 1L, 10, 5));
        products.save(productWithStock(2L, 1L, 10, 5));
        Long draftId = service.generateDraftOrders().get(0).getId();
        Product inactive = products.findById(2L).get();
        inactive.deactivate();
        products.save(inactive);

        service.generateDraftOrders();

        PurchaseOrder draft = orders.findById(draftId).get();
        assertEquals(1, draft.getLines().size());
        assertEquals(1L, draft.getLines().get(0).getProductId());
    }

    @Test
    void editingOneProductUpdatesOnlyItsLinesRightAway() {
        products.save(productWithStock(1L, 1L, 10, 5));
        products.save(productWithStock(2L, 1L, 10, 5));
        Long draftId = service.generateDraftOrders().get(0).getId();
        // El 3 también necesita pedido, pero editar el 1 no debe crear borradores de otros.
        products.save(productWithStock(3L, 2L, 10, 5));
        Product edited = products.findById(1L).get();
        edited.changePrices(new BigDecimal("3500"), new BigDecimal("2600"));
        products.save(edited);

        service.refreshDraftsFor(1L);

        PurchaseOrder draft = orders.findById(draftId).get();
        assertEquals(new BigDecimal("2600"), draft.getLines().stream()
                .filter(l -> l.getProductId().equals(1L)).findFirst().get().getUnitCost());
        assertEquals(1, orders.findByStatus(OrderStatus.DRAFT).size());
    }

    @Test
    void aProductMovedToAnotherSupplierKeepsItsQuantity() {
        products.save(productWithStock(1L, 1L, 10, 5));
        products.save(productWithStock(2L, 1L, 10, 5));
        PurchaseOrder draft = service.generateDraftOrders().get(0);
        draft.updateLine(1L, 9, false);
        orders.save(draft);
        Product moved = products.findById(1L).get();
        moved.assignSupplier(2L);
        products.save(moved);

        service.refreshDraftsFor(1L);

        PurchaseOrder postobon = orders.findByStatus(OrderStatus.DRAFT).stream()
                .filter(o -> o.getSupplierId().equals(2L)).findFirst().get();
        assertEquals(9, postobon.getLines().get(0).getQuantityOrdered());
        assertEquals(1, orders.findById(draft.getId()).get().getLines().size());
    }

    @Test
    void whatIsAlreadyOnTheWayIsNotOrderedAgain() {
        // Hay 5 en stock y 20 más en un pedido aprobado: 25 supera el ROP de 10.
        products.save(productWithStock(1L, 1L, 10, 5));
        PurchaseOrder onTheWay = draft(1L, 1L, 20, "2300");
        onTheWay.approve(NOW);
        orders.save(onTheWay);

        assertTrue(service.generateDraftOrders().isEmpty());
    }

    @Test
    void theAnalysisOnlyUsesWhatIsLeftOfTheWeeklyBudget() {
        // 500.000 de presupuesto, ya se aprobaron 480.000 esta semana: quedan 20.000.
        PurchaseOrder spent = draft(2L, 99L, 1, "480000");
        spent.approve(NOW);
        orders.save(spent);
        products.save(productWithStock(1L, 1L, 0, 5));
        sell(1L, 2, 1, 30);

        ReplenishmentSummary summary = service.runReplenishmentAnalysis();

        // El borrador de 43.700 cabía en 500.000 pero no en los 20.000 que quedan.
        assertEquals(1, summary.budget().deferredOrderIds().size());
        assertTrue(summary.budget().fundedOrderIds().isEmpty());
    }

    private PurchaseOrder draft(Long supplierId, Long productId, int quantity, String unitCost) {
        return orders.save(new PurchaseOrder(null, supplierId, OrderStatus.DRAFT, false, false, NOW,
                null, null, null, List.of(new PurchaseOrderLine(null, null, productId, quantity, 0,
                        new BigDecimal(unitCost), false))));
    }

    /** Producto con un ROP ya guardado y un lote con 'stock' unidades vendibles. */
    private Product productWithStock(Long id, Long supplierId, int reorderPoint, int stock) {
        batches.save(new Batch(id, id, stock, stock, null, NOW, new BigDecimal("2300"),
                null, null, 0L));
        return new Product(id, "100" + id, "Producto " + id, new BigDecimal("3000"),
                new BigDecimal("2300"), false, supplierId, 4, reorderPoint, true, 0L);
    }

    private static Product product(Long id, Long supplierId, int safetyStock) {
        return new Product(id, "100" + id, "Producto " + id, new BigDecimal("3000"),
                new BigDecimal("2300"), false, supplierId, safetyStock, 0, true, 0L);
    }

    /** Una venta cerrada por día, desde hace 'fromDaysAgo' hasta hace 'toDaysAgo' días. */
    private void sell(Long productId, int units, int fromDaysAgo, int toDaysAgo) {
        for (int daysAgo = fromDaysAgo; daysAgo <= toDaysAgo; daysAgo++) {
            Instant moment = NOW.minus(daysAgo, ChronoUnit.DAYS);
            SaleItem item = new SaleItem(null, null, productId, 1L, units, new BigDecimal("3000"), null);
            sales.save(new Sale(null, 1L, moment, moment.plusSeconds(300), List.of(item)));
        }
    }
}
