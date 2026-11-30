package com.iot.project.ChangeRequest;

import com.iot.project.QualityCase.QualityCaseResolveRequest;

import java.time.LocalDateTime;

public record ChangeRequestResponse(
        Long id,
        ChangeRequestType requestType,
        Long qualityCaseId,
        String caseCode,
        String caseTitle,
        QualityCaseResolveRequest payload,
        ChangeRequestStatus status,
        String requestedBy,
        String decidedBy,
        LocalDateTime decidedAt,
        String rejectReason,
        LocalDateTime createdAt
) {
    static ChangeRequestResponse from(ChangeRequest r) {
        return new ChangeRequestResponse(r.getId(), r.getRequestType(), r.getQualityCase().getId(),
                r.getQualityCase().getCaseCode(), r.getQualityCase().getTitle(), r.getPayload(), r.getStatus(),
                r.getRequestedBy(), r.getDecidedBy(), r.getDecidedAt(), r.getRejectReason(), r.getCreatedAt());
    }
}
