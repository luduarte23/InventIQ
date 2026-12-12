package com.inventiq.application.admin;

import java.math.BigDecimal;

/**
 * Indicadores del inicio del administrador: presupuesto de la semana y cuánto ya se
 * comprometió en pedidos aprobados, borradores y alertas pendientes y unidades vendidas hoy.
 */
public record AdminDashboard(BigDecimal weeklyBudget, BigDecimal committedThisWeek,
                             int pendingDrafts, int openAlerts, int unitsSoldToday) {

    /** Porcentaje del presupuesto ya comprometido, de 0 a 100 (para la barra). */
    public int budgetUsedPercent() {
        if (weeklyBudget.signum() == 0) {
            return committedThisWeek.signum() > 0 ? 100 : 0;
        }
        int percent = committedThisWeek.multiply(BigDecimal.valueOf(100))
                .divide(weeklyBudget, 0, java.math.RoundingMode.DOWN).intValue();
        return Math.min(100, percent);
    }
}
