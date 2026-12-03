package com.iot.project.ChangeRequest;

import com.iot.project.QualityCase.CaseStatus;
import com.iot.project.QualityCase.QualityCase;
import com.iot.project.QualityCase.QualityCaseAlreadyResolvedException;
import com.iot.project.QualityCase.QualityCaseNotFoundException;
import com.iot.project.QualityCase.QualityCaseRepository;
import com.iot.project.QualityCase.QualityCaseResolveRequest;
import com.iot.project.QualityCase.QualityCaseService;
import com.iot.project.common.CurrentUser;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

import java.util.List;

@Service
@RequiredArgsConstructor
public class ChangeRequestService {

    private final ChangeRequestRepository changeRequestRepository;
    private final QualityCaseRepository qualityCaseRepository;
    private final QualityCaseService qualityCaseService;

    // 팀원의 해결 요청: 사례 행을 잠가 같은 사례의 동시 요청을 줄 세우고, 대기 중인 요청이 있으면 409
    // 원인·조치 필수 검사는 요청 DTO(@Valid), 토큰 길이 검사는 승인 때 resolve가 한다
    @Transactional
    public ChangeRequestResponse requestResolve(Long qualityCaseId, QualityCaseResolveRequest request) {
        QualityCase qualityCase = qualityCaseRepository.findByIdForUpdate(qualityCaseId)
                .filter(c -> !c.isDeleted())
                .orElseThrow(() -> new QualityCaseNotFoundException(qualityCaseId));
        if (qualityCase.getStatus() == CaseStatus.RESOLVED) {
            throw new QualityCaseAlreadyResolvedException(qualityCaseId);
        }
        if (changeRequestRepository.existsByQualityCaseIdAndStatus(qualityCaseId, ChangeRequestStatus.PENDING)) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "이미 승인 대기 중인 해결 요청이 있습니다. qualityCaseId=" + qualityCaseId);
        }
        return ChangeRequestResponse.from(
                changeRequestRepository.save(new ChangeRequest(qualityCase, request, CurrentUser.username())));
    }

    @Transactional(readOnly = true)
    public List<ChangeRequestResponse> findAll(Long qualityCaseId) {
        List<ChangeRequest> requests = qualityCaseId == null ? changeRequestRepository.findAllWithCase()
                : changeRequestRepository.findAllWithCaseByQualityCaseId(qualityCaseId);
        return requests.stream().map(ChangeRequestResponse::from).toList();
    }

    // 승인 = APPROVED로 바꾼 뒤(resolve가 대기 요청이 있으면 거절하므로 먼저) 같은 트랜잭션에서 기존 resolve 실행. resolve가 실패하면 롤백되어 PENDING으로 남는다
    @Transactional
    public ChangeRequestResponse approve(Long id) {
        ChangeRequest request = getPending(id);
        request.approve(CurrentUser.username());
        qualityCaseService.resolve(request.getQualityCase().getId(), request.getPayload());
        return ChangeRequestResponse.from(request);
    }

    @Transactional
    public ChangeRequestResponse reject(Long id, String reason) {
        ChangeRequest request = getPending(id);
        request.reject(CurrentUser.username(), reason);
        return ChangeRequestResponse.from(request);
    }

    private ChangeRequest getPending(Long id) {
        ChangeRequest request = changeRequestRepository.findByIdForUpdate(id)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "승인 요청을 찾을 수 없습니다. id=" + id));
        if (request.getStatus() != ChangeRequestStatus.PENDING) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "이미 처리된 승인 요청입니다. id=" + id + ", 상태=" + request.getStatus());
        }
        return request;
    }
}
