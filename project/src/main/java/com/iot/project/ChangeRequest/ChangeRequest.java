package com.iot.project.ChangeRequest;

import com.iot.project.QualityCase.QualityCase;
import com.iot.project.QualityCase.QualityCaseResolveRequest;
import jakarta.persistence.*;
import lombok.AccessLevel;
import lombok.Getter;
import lombok.NoArgsConstructor;
import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.type.SqlTypes;

import java.time.LocalDateTime;

// 팀원(MEMBER)의 확정 요청. 최종 담당자(APPROVER)가 승인하면 그때 실제 변경을 실행한다 (ADR 0002 2단계)
@Getter
@Entity
@Table(name = "change_request")
@NoArgsConstructor(access = AccessLevel.PROTECTED)
public class ChangeRequest {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    @Column(nullable = false)
    private Long id;

    @Column(length = 30, nullable = false)
    @Enumerated(EnumType.STRING)
    private ChangeRequestType requestType;

    @JoinColumn(name = "quality_case_id", nullable = false)
    @ManyToOne(fetch = FetchType.LAZY)
    private QualityCase qualityCase;

    // 요청 본문 그대로 (RESOLVE: 원인·조치·결과)
    @JdbcTypeCode(SqlTypes.JSON)
    @Column(columnDefinition = "json", nullable = false)
    private QualityCaseResolveRequest payload;

    @Column(length = 30, nullable = false)
    @Enumerated(EnumType.STRING)
    private ChangeRequestStatus status;

    @Column(length = 50, nullable = false)
    private String requestedBy;

    @Column(length = 50)
    private String decidedBy;

    private LocalDateTime decidedAt;

    @Column(columnDefinition = "TEXT")
    private String rejectReason;

    @Column(nullable = false)
    private LocalDateTime createdAt;

    public ChangeRequest(QualityCase qualityCase, QualityCaseResolveRequest payload, String requestedBy) {
        this.requestType = ChangeRequestType.RESOLVE;
        this.qualityCase = qualityCase;
        this.payload = payload;
        this.status = ChangeRequestStatus.PENDING;
        this.requestedBy = requestedBy;
        this.createdAt = LocalDateTime.now();
    }

    public void approve(String approver) {
        decide(ChangeRequestStatus.APPROVED, approver, null);
    }

    public void reject(String approver, String reason) {
        decide(ChangeRequestStatus.REJECTED, approver, reason);
    }

    private void decide(ChangeRequestStatus result, String approver, String reason) {
        this.status = result;
        this.decidedBy = approver;
        this.decidedAt = LocalDateTime.now();
        this.rejectReason = reason;
    }
}
