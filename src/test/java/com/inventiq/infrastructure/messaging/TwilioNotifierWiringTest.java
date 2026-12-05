package com.inventiq.infrastructure.messaging;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;

import com.inventiq.domain.port.MessageNotifier;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;

/**
 * Con inventiq.notifier=twilio, Spring usa el adaptador de Twilio y la app arranca aunque falten
 * las credenciales. Se vacían a propósito: si en el computador existen las variables de
 * entorno de Twilio, esta prueba no debe enviar un mensaje real.
 */
@SpringBootTest(properties = {
        "inventiq.notifier=twilio",
        "inventiq.twilio.account-sid=",
        "inventiq.twilio.auth-token=",
        "inventiq.twilio.from="})
class TwilioNotifierWiringTest {

    @Autowired
    private MessageNotifier notifier;

    @Test
    void withTwilioSelectedTheAppStartsEvenWithoutCredentials() {
        assertInstanceOf(TwilioMessageNotifier.class, notifier);
        assertFalse(notifier.send("+573001234567", "Hola").success());
    }
}
