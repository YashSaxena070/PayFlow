package com.payflow.audit.controller;

import com.payflow.audit.dto.AuditLogResponse;
import com.payflow.audit.service.AuditService;
import com.payflow.common.dto.ApiResponse;
import com.payflow.common.dto.PageResponse;
import com.payflow.common.tracing.CorrelationIdContext;
import com.payflow.identity.security.CurrentPrincipal;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/v1/audit-logs")
@Tag(name = "Audit log")
public class AuditController {

    private final AuditService auditService;

    public AuditController(AuditService auditService) {
        this.auditService = auditService;
    }

    @GetMapping
    @PreAuthorize("hasAuthority('audit:read')")
    @Operation(summary = "List audit log entries for the merchant, newest first")
    public ApiResponse<PageResponse<AuditLogResponse>> list(@RequestParam(required = false) String action,
                                                            @RequestParam(required = false) String resourceType,
                                                            @RequestParam(required = false) String resourceId,
                                                            @RequestParam(required = false) Integer page,
                                                            @RequestParam(required = false) Integer size) {
        return ApiResponse.of(auditService.list(CurrentPrincipal.merchantId(), action, resourceType, resourceId, page, size),
                CorrelationIdContext.get());
    }
}
