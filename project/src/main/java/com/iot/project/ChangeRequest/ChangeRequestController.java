package com.iot.project.ChangeRequest;

import com.iot.project.QualityCase.QualityCaseResolveRequest;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.*;

import java.util.List;

// 승인·반려는 SecurityConfig에서 APPROVER만. 요청·조회는 로그인 사용자 모두
@RestController
@RequestMapping("/api")
@RequiredArgsConstructor
public class ChangeRequestController {

    private final ChangeRequestService changeRequestService;

    @PostMapping("/quality-cases/{id}/resolve-requests")
    @ResponseStatus(HttpStatus.CREATED)
    public ChangeRequestResponse requestResolve(@PathVariable Long id, @Valid @RequestBody QualityCaseResolveRequest request) {
        return changeRequestService.requestResolve(id, request);
    }

    @GetMapping("/change-requests")
    public List<ChangeRequestResponse> findAll(@RequestParam(required = false) Long qualityCaseId) {
        return changeRequestService.findAll(qualityCaseId);
    }

    @PostMapping("/change-requests/{id}/approve")
    public ChangeRequestResponse approve(@PathVariable Long id) {
        return changeRequestService.approve(id);
    }

    @PostMapping("/change-requests/{id}/reject")
    public ChangeRequestResponse reject(@PathVariable Long id, @Valid @RequestBody RejectRequest request) {
        return changeRequestService.reject(id, request.reason());
    }
}
