package com.inventiq.application;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.text.DecimalFormat;
import java.text.DecimalFormatSymbols;
import java.util.Locale;

/**
 * Pesos colombianos como los lee una persona: separador de miles y sin decimales ("$ 351.100").
 * Lo usan las pantallas (a través de Formats), la auditoría y los mensajes de WhatsApp, para que
 * un mismo monto se vea igual en todas partes.
 */
public final class Pesos {

    private Pesos() {
    }

    public static String format(BigDecimal value) {
        if (value == null) {
            return "";
        }
        DecimalFormat format = new DecimalFormat("#,##0", DecimalFormatSymbols.getInstance(Locale.of("es", "CO")));
        return "$ " + format.format(value.setScale(0, RoundingMode.HALF_UP));
    }
}
