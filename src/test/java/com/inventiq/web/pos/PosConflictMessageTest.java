package com.inventiq.web.pos;

import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;
import static org.mockito.Mockito.doThrow;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.flash;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.redirectedUrl;

import com.inventiq.application.pos.SalesService;
import com.inventiq.domain.model.Sale;
import com.inventiq.support.TestUsers;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.dao.OptimisticLockingFailureException;
import org.springframework.mock.web.MockHttpSession;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;

/**
 * Si los reintentos no alcanzan (B16), el cajero ve un mensaje claro y sigue en la pantalla de
 * ventas, en lugar de la página de error que se mostraba en la Entrega 2.
 */
@SpringBootTest
@AutoConfigureMockMvc
class PosConflictMessageTest {

    @Autowired
    private MockMvc mockMvc;

    @MockitoBean
    private SalesService salesService;

    @BeforeEach
    void setUp() {
        Sale started = mock(Sale.class);
        when(started.getId()).thenReturn(55L);
        when(salesService.startSale(anyLong())).thenReturn(started);
        when(salesService.scan(anyLong(), anyString(), anyInt()))
                .thenThrow(new OptimisticLockingFailureException("choque de versiones"));
        doThrow(new OptimisticLockingFailureException("choque de versiones"))
                .when(salesService).cancelSale(anyLong());
    }

    @Test
    void aConflictWhileScanningShowsAMessageInsteadOfAnErrorPage() throws Exception {
        scan(new MockHttpSession());
    }

    @Test
    void aConflictWhileCancellingKeepsTheSaleOpen() throws Exception {
        MockHttpSession session = new MockHttpSession();
        scan(session);

        mockMvc.perform(post("/pos/cancel").session(session).with(TestUsers.cashier()).with(csrf()))
                .andExpect(redirectedUrl("/pos"))
                .andExpect(flash().attribute("error", PosController.CONFLICT_MESSAGE));
    }

    private void scan(MockHttpSession session) throws Exception {
        mockMvc.perform(post("/pos/scan").session(session).with(TestUsers.cashier()).with(csrf())
                        .param("barcode", "7700000000001").param("quantity", "1"))
                .andExpect(redirectedUrl("/pos"))
                .andExpect(flash().attribute("error", PosController.CONFLICT_MESSAGE));
    }
}
