package com.inventiq.application.admin;

import java.time.Clock;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.TreeSet;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import com.inventiq.domain.model.AuditAction;
import com.inventiq.domain.model.AuditLog;
import com.inventiq.domain.model.User;
import com.inventiq.domain.port.AuditLogRepository;
import com.inventiq.domain.port.UserRepository;

@Service
public class AuditQueryServiceImpl implements AuditQueryService {

    private final AuditLogRepository auditLogs;
    private final UserRepository users;
    private final Clock clock;

    public AuditQueryServiceImpl(AuditLogRepository auditLogs, UserRepository users, Clock clock) {
        this.auditLogs = auditLogs;
        this.users = users;
        this.clock = clock;
    }

    @Override
    @Transactional(readOnly = true)
    public List<AuditEntry> recentDecisions(AuditAction action, String entityType) {
        boolean anyEntity = entityType == null || entityType.isBlank();
        Map<Long, String> names = new HashMap<>();
        List<AuditEntry> result = new ArrayList<>();
        for (AuditLog log : auditLogs.findRecent(MAX_ENTRIES)) {
            if (action != null && log.action() != action) {
                continue;
            }
            if (!anyEntity && !entityType.equals(log.entityType())) {
                continue;
            }
            result.add(new AuditEntry(log.id(),
                    LocalDateTime.ofInstant(log.createdAt(), clock.getZone()),
                    actorName(log.actorUserId(), names), log.action(), log.entityType(),
                    log.entityId(), log.details()));
        }
        return result;
    }

    @Override
    @Transactional(readOnly = true)
    public List<String> entityTypes() {
        TreeSet<String> types = new TreeSet<>();
        for (AuditLog log : auditLogs.findRecent(MAX_ENTRIES)) {
            types.add(log.entityType());
        }
        return List.copyOf(types);
    }

    /** Sin usuario la decisión fue del motor. Cada usuario se busca una sola vez. */
    private String actorName(Long userId, Map<Long, String> names) {
        if (userId == null) {
            return AuditEntry.SYSTEM;
        }
        return names.computeIfAbsent(userId, id -> users.findById(id)
                .map(User::getUsername)
                .orElse("Usuario #" + id));
    }
}