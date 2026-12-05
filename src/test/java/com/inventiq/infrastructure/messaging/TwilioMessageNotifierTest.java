package com.inventiq.infrastructure.messaging;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.content;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.header;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.method;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.requestTo;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withServerError;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withStatus;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withSuccess;

import com.inventiq.domain.port.NotificationResult;
import java.nio.charset.StandardCharsets;
import java.util.Base64;
import java.util.Map;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpMethod;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.mock.http.client.MockClientHttpRequest;
import org.springframework.test.web.client.MockRestServiceServer;
import org.springframework.web.client.RestClient;

/** El adaptador de Twilio contra un Twilio simulado: sin red y sin credenciales reales. */
class TwilioMessageNotifierTest {

    private static final String BASE_URL = "https://api.twilio.test";
    private static final String SID = "ACprueba";
    private static final String TOKEN = "token-secreto-de-prueba";
    private static final String FROM = "+17372508034";
    private static final String TO = "+573001234567";
    private static final String MESSAGES_URL = BASE_URL + "/2010-04-01/Accounts/" + SID + "/Messages.json";

    private final RestClient.Builder builder = RestClient.builder();
    private final MockRestServiceServer twilio = MockRestServiceServer.bindTo(builder).build();

    private TwilioMessageNotifier notifier(String contentSid) {
        return new TwilioMessageNotifier(builder, BASE_URL, SID, TOKEN, FROM, contentSid);
    }

    @Test
    void sendsTheTextWithTheCredentialsAndTheWhatsappPrefix() {
        String basicAuth = "Basic " + Base64.getEncoder()
                .encodeToString((SID + ":" + TOKEN).getBytes(StandardCharsets.UTF_8));
        twilio.expect(requestTo(MESSAGES_URL))
                .andExpect(method(HttpMethod.POST))
                .andExpect(header("Authorization", basicAuth))
                .andExpect(content().formDataContains(Map.of(
                        "From", "whatsapp:" + FROM, "To", "whatsapp:" + TO, "Body", "Pedido #7")))
                .andRespond(withSuccess("{\"sid\":\"SM123\",\"status\":\"queued\"}", MediaType.APPLICATION_JSON));

        NotificationResult result = notifier("").send(TO, "Pedido #7");

        assertTrue(result.success());
        assertEquals("SM123", result.providerMessageId());
        twilio.verify();
    }

    @Test
    void withATestTemplateItSendsTheTemplateInsteadOfTheText() {
        twilio.expect(requestTo(MESSAGES_URL))
                .andExpect(content().formDataContains(Map.of("ContentSid", "HXplantilla")))
                .andExpect(request -> assertFalse(
                        ((MockClientHttpRequest) request).getBodyAsString().contains("Body=")))
                .andRespond(withSuccess("{\"sid\":\"SM456\"}", MediaType.APPLICATION_JSON));

        NotificationResult result = notifier("HXplantilla").send(TO, "Pedido #7");

        assertTrue(result.success());
        twilio.verify();
    }

    @Test
    void aRejectionFromTwilioBecomesAFailureWithItsCode() {
        twilio.expect(requestTo(MESSAGES_URL))
                .andRespond(withStatus(HttpStatus.BAD_REQUEST).contentType(MediaType.APPLICATION_JSON)
                        .body("{\"code\":63015,\"message\":\"Recipient has not joined the Sandbox\"}"));

        NotificationResult result = notifier("").send(TO, "Pedido #7");

        assertFalse(result.success());
        assertTrue(result.errorMessage().contains("63015"), result.errorMessage());
        assertFalse(result.errorMessage().contains(TOKEN), "El token nunca va en el mensaje de error");
    }

    @Test
    void ifTwilioFailsTheApplicationKeepsGoing() {
        twilio.expect(requestTo(MESSAGES_URL)).andRespond(withServerError());

        NotificationResult result = notifier("").send(TO, "Pedido #7");

        assertFalse(result.success());
    }

    @Test
    void anInvalidNumberIsRejectedWithoutCallingTwilio() {
        NotificationResult result = notifier("").send("3001234567", "Pedido #7");

        assertFalse(result.success());
        twilio.verify();   // no se esperaba ninguna llamada
    }

    @Test
    void anEmptyMessageIsRejectedWithoutCallingTwilio() {
        assertFalse(notifier("").send(TO, "  ").success());
        twilio.verify();
    }

    @Test
    void withoutCredentialsItFailsClearlyWithoutCallingTwilio() {
        TwilioMessageNotifier unconfigured = new TwilioMessageNotifier(builder, BASE_URL, "", "", "", "");

        NotificationResult result = unconfigured.send(TO, "Pedido #7");

        assertFalse(result.success());
        assertTrue(result.errorMessage().contains("no está configurado"));
        twilio.verify();
    }
}