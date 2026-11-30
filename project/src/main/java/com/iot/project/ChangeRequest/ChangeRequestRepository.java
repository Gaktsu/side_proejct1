package com.iot.project.ChangeRequest;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;

import jakarta.persistence.LockModeType;
import java.util.List;
import java.util.Optional;

public interface ChangeRequestRepository extends JpaRepository<ChangeRequest, Long> {

    // 화면 목록: 사례 제목까지 (최신순). 삭제된 사례의 요청은 숨긴다 (삭제된 사례는 다른 API에서도 404)
    @Query("select r from ChangeRequest r join fetch r.qualityCase q where q.deletedAt is null order by r.id desc")
    List<ChangeRequest> findAllWithCase();

    @Query("select r from ChangeRequest r join fetch r.qualityCase q where q.id = :caseId and q.deletedAt is null order by r.id desc")
    List<ChangeRequest> findAllWithCaseByQualityCaseId(Long caseId);

    boolean existsByQualityCaseIdAndStatus(Long qualityCaseId, ChangeRequestStatus status);

    // 같은 요청을 두 번 승인하지 않게 행을 잠근다
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select r from ChangeRequest r where r.id = :id")
    Optional<ChangeRequest> findByIdForUpdate(Long id);
}
