package com.inventiq.web.error;

import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.not;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.view;

import com.inventiq.support.TestUsers;
import jakarta.servlet.RequestDispatcher;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;

/**
 * Las páginas de error propias (A17). MockMvc no hace el reenvío interno a /error que hace
 * el servidor real, así que aquí se llama a /error directamente, con los mismos datos
 * que pone el servidor (código y dirección pedida).
 */
@SpringBootTest
@AutoConfigureMockMvc
class ErrorPagesTest {

    @Autowired
    private MockMvc mockMvc;

    private static MockHttpServletRequestBuilder errorPage(int statusCode, String path) {
        return get("/error")
                .accept(MediaType.TEXT_HTML)
                .requestAttr(RequestDispatcher.ERROR_STATUS_CODE, statusCode)
                .requestAttr(RequestDispatcher.ERROR_REQUEST_URI, path);
    }

    @Test
    void withoutPermissionItShowsThePageInSpanish() throws Exception {
        mockMvc.perform(errorPage(403, "/settings").with(TestUsers.cashier()))
                .andExpect(status().isForbidden())
                .andExpect(view().name("error/403"))
                .andExpect(content().string(containsString("No tienes permiso")))
                .andExpect(content().string(containsString("Volver al inicio")));
    }

    @Test
    void anUnknownAddressShowsThePageWithThatAddress() throws Exception {
        mockMvc.perform(errorPage(404, "/no-existe").with(TestUsers.admin()))
                .andExpect(status().isNotFound())
                .andExpect(view().name("error/404"))
                .andExpect(content().string(containsString("Esta página no existe")))
                .andExpect(content().string(containsString("/no-existe")));
    }

    @Test
    void anInternalErrorShowsAGenericPageWithoutTechnicalDetails() throws Exception {
        mockMvc.perform(errorPage(500, "/orders").with(TestUsers.admin()))
                .andExpect(status().isInternalServerError())
                .andExpect(view().name("error/5xx"))
                .andExpect(content().string(containsString("Algo salió mal")))
                .andExpect(content().string(not(containsString("Exception"))));
    }
}