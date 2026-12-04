package com.inventiq.web.pricing;

import java.math.BigDecimal;

/** DTO de entrada: el porcentaje que escribe el administrador para un lote. */
public class DiscountForm {

    private BigDecimal percent;

    public BigDecimal getPercent() {
        return percent;
    }

    public void setPercent(BigDecimal percent) {
        this.percent = percent;
    }
}
