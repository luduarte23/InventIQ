package com.inventiq.application.pricing;

import com.inventiq.application.concurrency.RetryOnConflict;
import com.inventiq.domain.model.Alert;
import com.inventiq.domain.model.AlertType;
import com.inventiq.domain.model.AuditAction;
import com.inventiq.domain.model.Batch;
import com.inventiq.domain.model.Product;
import com.inventiq.domain.port.AlertRepository;
import com.inventiq.domain.port.AlertService;
import com.inventiq.domain.port.AuditRecorder;
import com.inventiq.domain.port.BatchRepository;
import com.inventiq.domain.port.ProductRepository;
import com.inventiq.domain.port.SaleRepository;
import com.inventiq.domain.port.SettingsRepository;
import com.inventiq.domain.rules.ExpiryDiscount;
import com.inventiq.domain.rules.ExpiryDiscountCalculator;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.Clock;
import java.time.LocalDate;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Descuentos por vencimiento (MOD-04, FR-07, US-04). Solo orquesta: busca los lotes, le pide la
 * decisión a ExpiryDiscountCalculator, la guarda y la deja en la auditoría.
 *
 * Una venta puede estar moviendo el mismo lote: @RetryOnConflict repite la operación (B16).
 */
@Service
public class DiscountServiceImpl implements DiscountService {

    /** Con este nombre quedan los lotes en alertas y auditoría; D12 lo usa para enlazar la alerta. */
    public static final String BATCH_ENTITY = "Batch";

    private static final BigDecimal MAX_PERCENT = new BigDecimal("100");
    private static final DateTimeFormatter DATE = DateTimeFormatter.ofPattern("dd/MM/yyyy");

    private final ProductRepository products;
    private final BatchRepository batches;
    private final SettingsRepository settings;
    private final AlertRepository alertRepository;
    private final AlertService alerts;
    private final AuditRecorder audit;
    private final Clock clock;
    private final ProductVelocity velocity;

    public DiscountServiceImpl(ProductRepository products, BatchRepository batches, SaleRepository sales,
                               SettingsRepository settings, AlertRepository alertRepository,
                               AlertService alerts, AuditRecorder audit, Clock clock) {
        this.products = products;
        this.batches = batches;
        this.settings = settings;
        this.alertRepository = alertRepository;
        this.alerts = alerts;
        this.audit = audit;
        this.clock = clock;
        this.velocity = new ProductVelocity(sales, settings, clock);
    }

    @Override
    @RetryOnConflict
    @Transactional
    public List<DiscountApplied> runDailyExpiryReview(LocalDate today) {
        // findExpiringBefore no incluye el día límite: se suma uno para cubrir el horizonte completo.
        LocalDate limit = today.plusDays(settings.get().getExpiryReviewHorizonDays() + 1L);
        List<DiscountApplied> changes = new ArrayList<>();
        for (Batch batch : batches.findExpiringBefore(limit)) {
            // Un lote vencido ya no se vende, y uno con decisión manual no se toca.
            if (batch.isExpired(today) || batch.isManualDiscount()) {
                continue;
            }
            Product product = products.findById(batch.getProductId()).orElseThrow();
            if (!product.isActive() || !product.isPerishable()) {
                continue;
            }
            Optional<ExpiryDiscount> discount = ExpiryDiscountCalculator.discountFor(batch,
                    batches.findAvailableByProduct(product.getId(), today),
                    velocity.of(product.getId()), product.getSalePrice(), today);
            if (discount.isEmpty()) {
                askTheAdministrator(batch, product);
            } else if (discount.get().percent().compareTo(batch.getDiscountPercent()) != 0) {
                changes.add(applyAutomatic(batch, discount.get()));
            }
        }
        return changes;
    }

    @Override
    @RetryOnConflict
    @Transactional
    public void setManualDiscount(Long batchId, BigDecimal percent, Long adminUserId) {
        if (percent == null || percent.signum() < 0 || percent.compareTo(MAX_PERCENT) > 0) {
            throw new IllegalArgumentException("El descuento debe ser un número entre 0 y 100");
        }
        Batch batch = findSellableBatch(batchId);
        BigDecimal before = batch.getDiscountPercent();
        // La columna guarda dos decimales.
        batch.setManualDiscount(percent.setScale(2, RoundingMode.HALF_UP));
        batches.save(batch);

        String details = percent.signum() == 0
                ? "Manual: el administrador decidió no descontar (antes " + text(before) + " %)"
                : "Manual: de " + text(before) + " % a " + text(percent) + " %";
        audit.record(AuditAction.DISCOUNT_APPLIED, BATCH_ENTITY, batchId, details, adminUserId);
        closeAlertOf(batchId);
    }

    @Override
    @RetryOnConflict
    @Transactional
    public void resumeAutomaticDiscount(Long batchId, Long adminUserId) {
        Batch batch = findSellableBatch(batchId);
        if (!batch.isManualDiscount()) {
            throw new IllegalArgumentException("El lote " + batchId + " ya tiene descuento automático");
        }
        batch.resumeAutomaticDiscount();
        batches.save(batch);
        audit.record(AuditAction.DISCOUNT_APPLIED, BATCH_ENTITY, batchId,
                "Vuelve a descuento automático desde la próxima revisión", adminUserId);
    }

    private DiscountApplied applyAutomatic(Batch batch, ExpiryDiscount discount) {
        BigDecimal before = batch.getDiscountPercent();
        batch.applyDiscount(discount.percent());
        batches.save(batch);

        String details = "Automático: de " + text(before) + " % a " + text(discount.percent()) + " %; "
                + discount.unitsAtRisk() + " de " + batch.getQuantityRemaining()
                + " unidades en riesgo, vence en " + discount.daysToExpire() + " días";
        if (discount.limitedByCost()) {
            details += "; la escala daba " + text(discount.scalePercent())
                    + " %, se limitó para no vender por debajo del costo";
        }
        audit.record(AuditAction.DISCOUNT_APPLIED, BATCH_ENTITY, batch.getId(), details, null);
        return new DiscountApplied(batch.getId(), before, discount.percent());
    }

    /** US-04 esc. 2: sin historial el sistema no decide. AlertService no repite una alerta abierta. */
    private void askTheAdministrator(Batch batch, Product product) {
        alerts.raise(AlertType.EXPIRING_WITHOUT_SALES_HISTORY,
                "El lote " + batch.getId() + " de " + product.getName() + " vence el "
                        + DATE.format(batch.getExpirationDate()) + " y el producto no tiene ventas "
                        + "recientes. Decide en Vencimientos si le pones un descuento o sigues sin él.",
                BATCH_ENTITY, batch.getId());
    }

    private void closeAlertOf(Long batchId) {
        for (Alert alert : alertRepository.findUnresolved()) {
            if (alert.getType() == AlertType.EXPIRING_WITHOUT_SALES_HISTORY
                    && alert.isAbout(BATCH_ENTITY, batchId)) {
                alert.resolve();
                alertRepository.save(alert);
            }
        }
    }

    /** El lote debe existir y poder venderse con descuento por vencimiento. */
    private Batch findSellableBatch(Long batchId) {
        Batch batch = batches.findById(batchId)
                .orElseThrow(() -> new IllegalArgumentException("El lote " + batchId + " no existe"));
        if (!batch.hasExpirationDate()) {
            throw new IllegalArgumentException("El lote " + batchId
                    + " no vence: no lleva descuento por vencimiento");
        }
        if (batch.isExpired(LocalDate.now(clock))) {
            throw new IllegalArgumentException("El lote " + batchId + " ya venció: no se puede vender");
        }
        if (batch.isDepleted()) {
            throw new IllegalArgumentException("El lote " + batchId + " ya no tiene unidades");
        }
        return batch;
    }

    /** 5.00 -> "5"; 12.50 -> "12.5". */
    private static String text(BigDecimal percent) {
        return percent.stripTrailingZeros().toPlainString();
    }
}
