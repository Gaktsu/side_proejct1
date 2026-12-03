package com.iot.project.QualityCase;

import org.springframework.http.HttpStatus;
import org.springframework.web.server.ResponseStatusException;

public class PendingResolveRequestException extends ResponseStatusException {
    public PendingResolveRequestException(Long id) {
        super(HttpStatus.CONFLICT, "승인 대기 중인 해결 요청이 있습니다. 먼저 승인하거나 반려하세요. id=" + id);
    }
}
