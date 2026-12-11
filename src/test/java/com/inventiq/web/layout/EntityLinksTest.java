package com.inventiq.web.layout;

import java.time.LocalDateTime;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import org.junit.jupiter.api.Test;

import com.inventiq.application.admin.AuditEntry;
import com.inventiq.domain.model.AuditAction;

/** Enlaces a la pantalla de cada entidad (D9 y D12). Prueba simple, sin Spring. */
class EntityLinksTest {

    private final EntityLinks links = new EntityLinks();

    @Test
    void eachEntityTypeOpensItsScreen() {
        assertEquals("/products/7/edit", links.of("Product", 7L));
        assertEquals("/orders/4", links.of("PurchaseOrder", 4L));
        assertEquals("/discounts/batches/9", links.of("Batch", 9L));
        assertEquals("/settings", links.of("Settings", 1L));
    }

    @Test
    void withoutEntityOrWithAnUnknownTypeThereIsNoLink() {
        assertNull(links.of(null, null));
        assertNull(links.of("Product", null));
        assertNull(links.of("Sale", 3L));
    }

    @Test
    void aStockAdjustmentHasNoLinkBecauseItsBatchMayNotExpire() {
        AuditEntry adjusted = entry(AuditAction.STOCK_ADJUSTED, "Batch", 9L);
        AuditEntry discounted = entry(AuditAction.DISCOUNT_APPLIED, "Batch", 9L);

        assertNull(links.forAudit(adjusted));
        assertEquals("/discounts/batches/9", links.forAudit(discounted));
    }

    private static AuditEntry entry(AuditAction action, String type, Long id) {
        return new AuditEntry(1L, LocalDateTime.of(2026, 12, 10, 10, 0), "admin", action, type, id, null);
    }
}