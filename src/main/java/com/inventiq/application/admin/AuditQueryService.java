package com.inventiq.application.admin;

import java.util.List;

import com.inventiq.domain.model.AuditAction;

/** Consulta de la auditoría (D9, FR-11): solo lee, nunca cambia nada. */
public interface AuditQueryService {

    /** Cuántas decisiones recientes se revisan como máximo. */
    int MAX_ENTRIES = 500;

    /**
     * Las decisiones más recientes, de la más nueva a la más vieja. Con action o entityType
     * en null (o entityType vacío) no se filtra por ese campo.
     */
    List<AuditEntry> recentDecisions(AuditAction action, String entityType);

    /** Los tipos de entidad que aparecen en las decisiones recientes, para el filtro. */
    List<String> entityTypes();
}