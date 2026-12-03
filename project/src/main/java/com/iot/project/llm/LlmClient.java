package com.iot.project.llm;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.client.JdkClientHttpRequestFactory;
import org.springframework.stereotype.Component;
import org.springframework.web.client.RestClient;
import tools.jackson.databind.json.JsonMapper;

import java.net.http.HttpClient;
import java.time.Duration;
import java.util.List;
import java.util.Map;

// 로컬 Ollama(/api/chat) 호출. 출력은 JSON 스키마(format)로 강제하고 그대로 파싱한다
// 기동 시 호출하지 않으므로 Ollama가 꺼져 있으면 분석의 LLM 단계만 실패한다 (Qdrant와 같은 방식)
@Component
public class LlmClient {

    static final Duration CONNECT_TIMEOUT = Duration.ofSeconds(2);
    // CPU 노트북에서 2.4B 모델로 1~3분 걸린다 (2026-11-28 측정: 입력 1,300토큰·출력 300토큰 107~188초)
    static final Duration READ_TIMEOUT = Duration.ofMinutes(10);
    private static final Map<String, Object> RESULT_SCHEMA = Map.of(
            "type", "object",
            "properties", Map.of(
                    "rootCauseCandidates", Map.of("type", "array", "items", Map.of("type", "string")),
                    "checkItems", Map.of("type", "array", "items", Map.of("type", "string")),
                    "summary", Map.of("type", "string")),
            "required", List.of("rootCauseCandidates", "checkItems", "summary"));

    private final RestClient restClient;
    private final String model;
    private final JsonMapper jsonMapper = JsonMapper.builder().build();

    public LlmClient(@Value("${llm.url:http://localhost:11434}") String url,
                     @Value("${llm.model:exaone3.5:2.4b}") String model) {
        JdkClientHttpRequestFactory requestFactory = new JdkClientHttpRequestFactory(
                HttpClient.newBuilder().connectTimeout(CONNECT_TIMEOUT).build());
        requestFactory.setReadTimeout(READ_TIMEOUT);
        this.restClient = RestClient.builder().baseUrl(url).requestFactory(requestFactory).build();
        this.model = model;
    }

    public LlmAnalysisResult analyze(String system, String user) {
        Map<String, Object> body = Map.of(
                "model", model,
                "stream", false,
                "format", RESULT_SCHEMA,
                // 요약·정리라 낮게. num_ctx는 입력+출력 합계: 신규 문제 1건 + 후보 5건이 모두 상한(1,024토큰)이어도 들어가게 (평소 입력은 약 1,300토큰)
                "options", Map.of("temperature", 0.2, "num_ctx", 8192),
                "messages", List.of(Map.of("role", "system", "content", system),
                        Map.of("role", "user", "content", user)));
        ChatResponse response = restClient.post().uri("/api/chat").body(body).retrieve().body(ChatResponse.class);
        try {
            return jsonMapper.readValue(response.message().content(), LlmAnalysisResult.class);
        } catch (RuntimeException e) {
            throw new IllegalStateException("LLM 응답 JSON 파싱 실패: " + response.message().content(), e);
        }
    }

    record ChatResponse(Message message) {
    }

    record Message(String content) {
    }
}
