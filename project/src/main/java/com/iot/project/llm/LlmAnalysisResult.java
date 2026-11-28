package com.iot.project.llm;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;

import java.util.List;

// LLM이 돌려주는 분석 결과. 필드는 Analysis의 aiRootCauseCandidates·aiCheckItems·aiSummary로 저장된다
@JsonIgnoreProperties(ignoreUnknown = true)
public record LlmAnalysisResult(List<String> rootCauseCandidates, List<String> checkItems, String summary) {
}
