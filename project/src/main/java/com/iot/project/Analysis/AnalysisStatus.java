package com.iot.project.Analysis;

// PENDING → SEARCHING → CANDIDATES_READY → ANALYZING → COMPLETED
//                     ↘ NO_CANDIDATES          ↘ FAILED (후보는 남김)
// SEARCHING·ANALYZING 어디서든 실패하면 FAILED. JEV는 건너뛰고 유효 후보를 그대로 LLM에 넘긴다 (2026-11-28)
public enum AnalysisStatus {
    PENDING,
    SEARCHING,
    // 근거로 쓸 수 있는 후보(invalid_reason NULL)가 1개 이상. 후보는 조회 가능하고 LLM 단계를 기다린다
    CANDIDATES_READY,
    // 로컬 LLM이 원인 후보·확인사항·요약을 만드는 중
    ANALYZING,
    // AI 결과 저장 완료
    COMPLETED,
    // 근거로 쓸 후보 0개. 장애가 아닌 정상 결과 (LLM은 부르지 않는다)
    NO_CANDIDATES,
    // 임베딩·Qdrant·LLM 실패 등. 자동 재시도 없음
    FAILED;

    // 진행 중이면 재요청을 막고(409), 끝났으면 재요청 시 지우고 새로 만든다
    public boolean isInProgress() {
        return this == PENDING || this == SEARCHING || this == CANDIDATES_READY || this == ANALYZING;
    }
}
