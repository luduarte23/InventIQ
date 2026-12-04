package com.inventiq.acceptance;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.inventiq.domain.model.Product;
import java.time.LocalDate;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Import;
import org.springframework.mock.web.MockHttpSession;
import org.springframework.transaction.annotation.Transactional;

/**
 * US-03 completa, desde la pantalla del cajero hasta H2 (B17).
 *
 * Nota sobre el escenario 1: el código de barras identifica al producto y no al lote, así que "el
 * cajero escanea el que vence el 08/10" se cumple porque FIFO descuenta del que vence primero.
 */
@SpringBootTest
@AutoConfigureMockMvc
@Transactional
@Import({AcceptanceStore.class, FixedDate.class})
class Us03BarcodeSaleAcceptanceTest {

    private static final String BARCODE = "7702001000012";

    @Autowired private AcceptanceStore store;

    private final MockHttpSession register = new MockHttpSession();
    private Long oct8;
    private Long oct30;

    /** Dado un producto con 6 unidades: 3 vencen el 08/10/2026 y 3 el 30/10/2026. */
    @BeforeEach
    void givenAProductWithTwoBatches() {
        Product yogurt = store.perishable(BARCODE, "Yogur de fresa");
        oct30 = store.batch(yogurt, 3, LocalDate.of(2026, 10, 30));
        oct8 = store.batch(yogurt, 3, LocalDate.of(2026, 10, 8));
    }

    @Test
    void scenario1_scanningTwiceDeductsTwoUnitsFromTheBatchThatExpiresFirst() throws Exception {
        // Cuando el cajero escanea el producto dos veces
        store.scan(register, BARCODE, 1);
        store.scan(register, BARCODE, 1);

        // Entonces al lote del 08/10 le queda 1 unidad y el del 30/10 sigue igual
        assertEquals(1, store.batch(oct8).getQuantityRemaining());
        assertEquals(3, store.batch(oct30).getQuantityRemaining());
        // y la venta queda registrada
        assertEquals("Venta registrada. Total: $ 8000.00", store.finishSale(register));
    }

    @Test
    void scenario2_anUnknownBarcodeIsRejectedAndTheCashierCanContinue() throws Exception {
        // Dada una venta en curso, cuando el cajero escanea un código que no existe
        store.scan(register, BARCODE, 1);
        store.scan(register, "0000000000000", 1);

        // Entonces el stock no cambia por ese escaneo y la venta sigue con su primera línea
        assertEquals(2, store.batch(oct8).getQuantityRemaining());
        assertEquals(3, store.batch(oct30).getQuantityRemaining());
        assertTrue(store.salesScreen(register).contains("Total: $ 4000.00"));

        // y el cajero puede continuar
        store.scan(register, BARCODE, 1);
        assertEquals("Venta registrada. Total: $ 8000.00", store.finishSale(register));
    }

    @Test
    void onlyAnUnknownBarcodeRegistersNoSale() throws Exception {
        store.scan(register, "0000000000000", 1);

        assertEquals(3, store.batch(oct8).getQuantityRemaining());
        assertFalse(store.salesScreen(register).contains("Yogur de fresa"));
        assertEquals(null, store.finishSale(register));
    }

    @Test
    void aSaleThatNeedsTwoBatchesIsShownInTwoLines() throws Exception {
        store.scan(register, BARCODE, 4);

        assertEquals(0, store.batch(oct8).getQuantityRemaining());
        assertEquals(2, store.batch(oct30).getQuantityRemaining());
        assertTrue(store.salesScreen(register).contains("Total: $ 16000.00"));
    }
}
