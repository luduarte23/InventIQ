package com.inventiq.web.pos;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.inventiq.application.pos.ScanResult;
import com.inventiq.domain.model.Product;
import com.inventiq.domain.model.SaleItem;
import java.math.BigDecimal;
import java.util.List;
import org.junit.jupiter.api.Test;

/** Cómo se arma la venta que ve el cajero (B15), sin Spring. */
class SaleScreenTest {

    private static final Product YOGURT = new Product(1L, "7702001000012", "Yogur de fresa",
            new BigDecimal("4000.00"), new BigDecimal("3000.00"), true, null, 0, 0, true, 0L);

    @Test
    void aLineWithDiscountShowsTheListPriceThePercentageAndTheChargedPrice() {
        SaleScreen screen = new SaleScreen(5L);

        screen.addScan(new ScanResult(YOGURT, List.of(item(2, "3200.00", "20.00")), new BigDecimal("6400.00")));

        SaleLineView line = screen.getLines().get(0);
        assertTrue(line.hasDiscount());
        assertEquals(new BigDecimal("4000.00"), line.listPrice());
        assertEquals("20 %", line.discountText());
        assertEquals(new BigDecimal("3200.00"), line.unitPrice());
        assertEquals(new BigDecimal("6400.00"), line.subtotal());
        assertEquals(new BigDecimal("6400.00"), screen.getTotal());
    }

    @Test
    void oneScanThatTouchesTwoBatchesShowsEachBatchWithItsOwnPrice() {
        SaleScreen screen = new SaleScreen(5L);

        screen.addScan(new ScanResult(YOGURT, List.of(item(1, "3400.00", "15.00"), item(3, "4000.00", "0.00")),
                new BigDecimal("15400.00")));

        assertEquals(2, screen.getLines().size());
        assertTrue(screen.getLines().get(0).hasDiscount());
        assertFalse(screen.getLines().get(1).hasDiscount());
    }

    @Test
    void thePercentageKeepsItsDecimalsOnlyWhenItHasThem() {
        assertEquals("7.5 %", view("7.50").discountText());
        assertEquals("10 %", view("10.00").discountText());
    }

    private static SaleItem item(int quantity, String unitPrice, String percent) {
        return new SaleItem(null, 5L, 1L, 9L, quantity, new BigDecimal(unitPrice), new BigDecimal(percent));
    }

    private static SaleLineView view(String percent) {
        return new SaleLineView("Yogur", 1, BigDecimal.TEN, new BigDecimal(percent), BigDecimal.TEN, BigDecimal.TEN);
    }
}
