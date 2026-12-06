package com.coolxer.plugin.denoise.service;

import com.coolxer.plugin.denoise.repository.AuditRepository;
import com.coolxer.plugin.denoise.util.JsonSupport;
import org.springframework.stereotype.Service;

@Service
public class AuditService {

    private final AuditRepository repository;

    public AuditService(AuditRepository repository) {
        this.repository = repository;
    }

    public void record(AuthService.Operator operator, String action, String targetType, String targetId,
                       Object before, Object after, String detail) {
        AuthService.Operator actual = operator == null ? AuthService.Operator.system() : operator;
        repository.insert(action, targetType, targetId, actual.id(), actual.name(), actual.source(),
                before == null ? null : JsonSupport.write(before),
                after == null ? null : JsonSupport.write(after),
                detail);
    }
}
