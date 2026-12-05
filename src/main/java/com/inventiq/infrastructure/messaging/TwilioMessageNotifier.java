package com.inventiq.infrastructure.messaging;

import com.inventiq.domain.port.MessageNotifier;
import com.inventiq.domain.port.NotificationResult;
import java.time.Duration;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.core.ParameterizedTypeReference;
import org.springframework.http.MediaType;
import org.springframework.http.client.SimpleClientHttpRequestFactory;
import org.springframework.stereotype.Component;
import org.springframework.util.LinkedMultiValueMap;
import org.springframework.util.MultiValueMap;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientResponseException;

/**
 * Notificador real de WhatsApp con Twilio (A15). Se activa con inventiq.notifier=twilio; si no,
 * sigue el LoggingMessageNotifier. Llama directamente a la API REST de Twilio (el mismo POST que
 * se puede hacer con curl), sin la librería de Twilio: es una sola llamada y así se prueba sin red.
 *
 * Cumple ACUERDOS §5.6: nunca lanza excepción. Si Twilio rechaza el mensaje, no responde o faltan
 * las credenciales, devuelve success = false y quien llamó registra la alerta NOTIFICATION_FAILED.
 *
 * Las credenciales se leen de variables de entorno (ver application.properties) y nunca se
 * escriben en el log ni en los mensajes de error.
 *
 * Modo de prueba: la cuenta gratuita de Twilio no permite enviar texto propio, solo plantillas.
 * Si inventiq.twilio.content-sid tiene una plantilla, se envía esa plantilla en lugar del texto,
 * y el texto completo queda en el log. Con una cuenta paga se deja vacío y se envía el texto real.
 */
@Component
@ConditionalOnProperty(name = "inventiq.notifier", havingValue = "twilio")
public class TwilioMessageNotifier implements MessageNotifier {

    private static final Logger LOG = LoggerFactory.getLogger(TwilioMessageNotifier.class);

    /** Formato internacional de ACUERDOS §3: "+" y de 8 a 15 dígitos, ej. +573001234567. */
    private static final Pattern WHATSAPP_NUMBER = Pattern.compile("\\+\\d{8,15}");
    private static final Pattern ERROR_CODE = Pattern.compile("\"code\"\\s*:\\s*(\\d+)");
    private static final Pattern ERROR_MESSAGE = Pattern.compile("\"message\"\\s*:\\s*\"([^\"]*)\"");

    /** Si Twilio no responde en este tiempo, el mensaje se da por fallido y la app sigue. */
    private static final Duration TIMEOUT = Duration.ofSeconds(10);

    private final RestClient rest;
    private final String accountSid;
    private final String from;
    private final String contentSid;
    private final boolean configured;

    @Autowired
    public TwilioMessageNotifier(
            @Value("${inventiq.twilio.base-url:https://api.twilio.com}") String baseUrl,
            @Value("${inventiq.twilio.account-sid:}") String accountSid,
            @Value("${inventiq.twilio.auth-token:}") String authToken,
            @Value("${inventiq.twilio.from:}") String from,
            @Value("${inventiq.twilio.content-sid:}") String contentSid) {
        this(RestClient.builder().requestFactory(withTimeouts()), baseUrl, accountSid, authToken, from, contentSid);
    }

    /** Para las pruebas: reciben un RestClient.Builder conectado a un servidor simulado. */
    TwilioMessageNotifier(RestClient.Builder builder, String baseUrl, String accountSid,
                          String authToken, String from, String contentSid) {
        this.accountSid = clean(accountSid);
        this.from = clean(from);
        this.contentSid = clean(contentSid);
        String token = clean(authToken);
        this.configured = !this.accountSid.isEmpty() && !token.isEmpty() && !this.from.isEmpty();
        if (configured) {
            builder.defaultHeaders(headers -> headers.setBasicAuth(this.accountSid, token));
        }
        this.rest = builder.baseUrl(baseUrl).build();

        if (!configured) {
            LOG.warn("inventiq.notifier=twilio, pero faltan TWILIO_ACCOUNT_SID, TWILIO_AUTH_TOKEN o "
                    + "TWILIO_WHATSAPP_FROM. Los mensajes no se enviarán y quedarán como alertas.");
        } else {
            LOG.info("Notificador de Twilio activo desde {} ({})", LoggingMessageNotifier.mask(this.from),
                    this.contentSid.isEmpty() ? "texto real" : "plantilla de la cuenta de prueba");
        }
    }

    @Override
    public NotificationResult send(String whatsappNumber, String body) {
        try {
            if (!configured) {
                return NotificationResult.failed("Twilio no está configurado: faltan las variables "
                        + "TWILIO_ACCOUNT_SID, TWILIO_AUTH_TOKEN o TWILIO_WHATSAPP_FROM");
            }
            if (whatsappNumber == null || !WHATSAPP_NUMBER.matcher(whatsappNumber).matches()) {
                return NotificationResult.failed(
                        "Número de WhatsApp no válido: debe tener el formato +573001234567");
            }
            if (body == null || body.isBlank()) {
                return NotificationResult.failed("El mensaje está vacío");
            }

            MultiValueMap<String, String> form = new LinkedMultiValueMap<>();
            form.add("From", "whatsapp:" + from);
            form.add("To", "whatsapp:" + whatsappNumber);
            if (contentSid.isEmpty()) {
                form.add("Body", body);
            } else {
                form.add("ContentSid", contentSid);
            }

            Map<String, Object> response = rest.post()
                    .uri("/2010-04-01/Accounts/{accountSid}/Messages.json", accountSid)
                    .contentType(MediaType.APPLICATION_FORM_URLENCODED)
                    .body(form)
                    .retrieve()
                    .body(new ParameterizedTypeReference<Map<String, Object>>() {});

            Object sid = response == null ? null : response.get("sid");
            if (sid == null) {
                return NotificationResult.failed("Twilio aceptó la petición pero no devolvió el id del mensaje");
            }
            LOG.info("[WhatsApp Twilio] id={} para={}", sid, LoggingMessageNotifier.mask(whatsappNumber));
            if (!contentSid.isEmpty()) {
                LOG.info("[WhatsApp Twilio] Se envió la plantilla de prueba. Texto que se habría enviado:\n{}", body);
            }
            return NotificationResult.ok(sid.toString());
        } catch (RestClientResponseException e) {
            // Twilio respondió con un error (credenciales, número no unido al sandbox, etc.).
            return NotificationResult.failed(describe(e));
        } catch (RuntimeException e) {
            // Sin red, tiempo agotado o cualquier otra falla: el flujo principal sigue.
            return NotificationResult.failed("No se pudo contactar a Twilio (" + e.getClass().getSimpleName() + ")");
        }
    }

    /** Arma un mensaje legible con el código de error de Twilio, sin incluir credenciales. */
    private static String describe(RestClientResponseException e) {
        String responseBody = e.getResponseBodyAsString();
        StringBuilder text = new StringBuilder("Twilio rechazó el mensaje (HTTP ")
                .append(e.getStatusCode().value()).append(')');
        Matcher code = ERROR_CODE.matcher(responseBody);
        if (code.find()) {
            text.append(", código ").append(code.group(1));
        }
        Matcher message = ERROR_MESSAGE.matcher(responseBody);
        if (message.find()) {
            text.append(": ").append(message.group(1));
        }
        return text.toString();
    }

    private static SimpleClientHttpRequestFactory withTimeouts() {
        SimpleClientHttpRequestFactory factory = new SimpleClientHttpRequestFactory();
        factory.setConnectTimeout(TIMEOUT);
        factory.setReadTimeout(TIMEOUT);
        return factory;
    }

    private static String clean(String value) {
        return value == null ? "" : value.trim();
    }
}