package com.iot.project.Analysis;

import com.iot.project.QualityCase.QualityCase;
import jakarta.persistence.*;
import lombok.AccessLevel;
import lombok.Getter;
import lombok.NoArgsConstructor;
import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.type.SqlTypes;

import java.time.LocalDateTime;
import java.util.List;

@Getter
@Entity
@Table(name = "analysis")
@NoArgsConstructor(access = AccessLevel.PROTECTED)
public class Analysis {
    // PK
    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    @Column(nullable = false)
    private Long id;

    // QualityCase의 FK
    @JoinColumn(name = "target_quality_case_id", nullable = false)
    @ManyToOne(fetch = FetchType.LAZY)
    private QualityCase qualityCase;

    // 분석 상태
    @Column(length = 30, nullable = false)
    @Enumerated(EnumType.STRING)
    private AnalysisStatus analysisStatus;

    // FAILED일 때만: 분석 자체가 실패한 이유 (후보가 걸러진 것은 실패가 아니라 여기 들어가지 않음)
    @Column(columnDefinition = "TEXT")
    private String errorMessage;

    // AI가 생성한 원인 후보
    @JdbcTypeCode(SqlTypes.JSON)
    @Column(columnDefinition = "json")
    private List<String> aiRootCauseCandidates;

    // 추가 확인사항
    @JdbcTypeCode(SqlTypes.JSON)
    @Column(columnDefinition = "json")
    private List<String> aiCheckItems;

    // AI 분석 요약
    @Column(columnDefinition = "TEXT")
    private String aiSummary;

    // 분석 실행 시각
    @Column(nullable = false)
    private LocalDateTime createdAt;

    // LLM 결과 저장. ANALYZING일 때만 (처리기 외에 바꾸는 곳이 없지만 재요청 삭제와 겹친 경우를 막는다)
    public boolean complete(List<String> rootCauseCandidates, List<String> checkItems, String summary) {
        if (analysisStatus != AnalysisStatus.ANALYZING) return false;
        this.aiRootCauseCandidates = rootCauseCandidates;
        this.aiCheckItems = checkItems;
        this.aiSummary = summary;
        this.analysisStatus = AnalysisStatus.COMPLETED;
        return true;
    }

    public Analysis(QualityCase qualityCase) {
        this.qualityCase = qualityCase;
        this.analysisStatus = AnalysisStatus.PENDING;
        this.createdAt = LocalDateTime.now();
    }
}
