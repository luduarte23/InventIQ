package com.inventiq.acceptance;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.inventiq.domain.model.Product;
import java.math.BigDecimal;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Import;
import org.springframework.mock.web.MockHttpSession;
import org.springframework.transaction.annotation.Transactional;

/**
 * US-04 (descuentos por vencimiento) de punta a punta en H2 (B17): la revisión diaria pone el
 * descuento o pregunta, el administrador decide y la caja cobra el precio que corresponde.
 */
@SpringBootTest
@AutoConfigureMockMvc
@Transactional
@Import({AcceptanceStore.class, FixedDate.class})
class Us04DynamicDiscountAcceptanceTest {

    private static final String BARCODE_A = "7703001000011";
    private static final String BARCODE_B = "7703001000028";

    @Autowired private AcceptanceStore store;

    private final MockHttpSession register = new MockHttpSession();

    @Test
    void scenario1_theReviewDiscountsTheBatchAtRiskAndTheRegisterChargesIt() throws Exception {
        // Dado el lote A: 15 unidades, vence en 10 días y se vende 1 por día (5 en riesgo)
        Product productA = store.perishable(BARCODE_A, "Producto A");
        store.soldOneUnitPerDay(productA);
        Long batchA = store.batch(productA, 15, store.today().plusDays(10));

        // Cuando corre la revisión diaria
        store.runDailyReview();

        // Entonces el sistema le pone el descuento de la escala: 10 días y 1/3 en riesgo, 5 %
        assertEquals(0, new BigDecimal("5").compareTo(store.batch(batchA).getDiscountPercent()));
        assertFalse(store.batch(batchA).isManualDiscount());

        // y el cajero lo cobra y lo ve: 4.000 menos 5 % son 3.800
        store.scan(register, BARCODE_A, 2);
        String screen = store.salesScreen(register);
        assertTrue(screen.contains("$ 4000.00"));
        assertTrue(screen.contains("5 %"));
        assertTrue(screen.contains("$ 3800.00"));
        assertEquals("Venta registrada. Total: $ 7600.00", store.finishSale(register));
    }

    @Test
    void scenario2_withoutHistoryTheAdministratorIsAskedAndSetsADiscount() throws Exception {
        // Dado el producto B sin historial, con un lote que vence en 10 días
        Product productB = store.perishable(BARCODE_B, "Producto B");
        Long batchB = store.batch(productB, 8, store.today().plusDays(10));

        // Cuando corre la revisión diaria
        store.runDailyReview();

        // Entonces no hay descuento automático y el administrador recibe la alerta
        assertEquals(0, store.batch(batchB).getDiscountPercent().signum());
        assertTrue(store.adminHome().contains("El lote " + batchB + " de Producto B"));
        assertTrue(store.discountsScreen().contains("1 lote necesita tu decisión"));

        // Cuando decide un 25 %, la alerta desaparece y la caja cobra el nuevo precio
        store.decideDiscount(batchB, "25");
        assertFalse(store.adminHome().contains("El lote " + batchB + " de Producto B"));
        store.scan(register, BARCODE_B, 1);
        assertEquals("Venta registrada. Total: $ 3000.00", store.finishSale(register));
    }

    @Test
    void scenario2_withoutHistoryTheAdministratorContinuesWithoutADiscount() throws Exception {
        Product productB = store.perishable(BARCODE_B, "Producto B");
        Long batchB = store.batch(productB, 8, store.today().plusDays(10));
        store.runDailyReview();

        // Cuando decide seguir sin descuento y la revisión corre al día siguiente
        store.decideDiscount(batchB, "0");
        store.runDailyReview();

        // Entonces no se le vuelve a preguntar y se cobra el precio de lista
        assertFalse(store.adminHome().contains("El lote " + batchB + " de Producto B"));
        store.scan(register, BARCODE_B, 1);
        assertEquals("Venta registrada. Total: $ 4000.00", store.finishSale(register));
    }
}
