package com.iot.project.QualityCase;

import com.anthropic.client.AnthropicClient;
import com.anthropic.client.okhttp.AnthropicOkHttpClient;
import com.anthropic.errors.AnthropicException;
import com.anthropic.models.beta.messages.BetaFallbacksParam;
import com.anthropic.models.beta.messages.BetaOutputConfig;
import com.anthropic.models.beta.messages.MessageCreateParams;
import com.anthropic.models.beta.messages.StructuredMessage;
import com.anthropic.models.beta.messages.StructuredMessageCreateParams;
import com.fasterxml.jackson.annotation.JsonPropertyDescription;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.web.server.ResponseStatusException;

import java.time.LocalDateTime;
import java.time.temporal.ChronoUnit;
import java.util.concurrent.ThreadLocalRandom;

// 시연용 "테스트 사례 자동 작성": 해결 사례 하나를 소재로 Claude가 원인이 없는 새 OPEN 문제를 다른 표현으로 쓴다
// 저장하지 않고 등록 화면 입력값만 돌려준다. 키가 없거나 호출이 실패하면 이 기능만 503
@Slf4j
@Service
public class SampleCaseService {

    static final String MODEL = "claude-sonnet-5-5";
    private static final String PROMPT = """
            자동차 부품 공장의 품질 담당자가 방금 발견한 품질 문제를 시스템에 처음 등록한다고 생각하고 한 건을 작성하라.
            아래 과거 사례와 같은 공정·불량 유형의 문제지만, 문장과 표현은 새로 써라 (과거 사례 문장을 그대로 옮기지 말 것).
            원인과 조치는 아직 모르는 상태다. 원인을 추측하거나 단정하지 말고, 현장에서 관찰한 증상·측정값·발생 상황만 쓴다.

            [과거 사례]
            공정: %s
            제품: %s
            불량 유형: %s
            관찰: %s
            """;

    private final QualityCaseRepository qualityCaseRepository;
    private final String apiKey;
    private volatile AnthropicClient client;

    public SampleCaseService(QualityCaseRepository qualityCaseRepository,
                             @Value("${anthropic.api-key:${ANTHROPIC_API_KEY:}}") String apiKey) {
        this.qualityCaseRepository = qualityCaseRepository;
        this.apiKey = apiKey;
    }

    // Claude가 채우는 부분만. 수량·LOT·날짜·제품·공정·설비는 코드가 정한다
    public record Written(
            @JsonPropertyDescription("불량 유형, 20자 이내") String defectType,
            @JsonPropertyDescription("증상 중심 제목, 40자 이내") String title,
            @JsonPropertyDescription("2~4문장의 문제 설명. 증상과 관찰만, 원인 추측 금지") String problemDescription) {
    }

    // 등록 화면(POST /api/quality-cases)의 입력값과 같은 모양
    public record Draft(Long productId, Long processId, Long equipmentId, String lotNo, LocalDateTime occurredAt,
                        String defectType, Integer productionQuantity, Integer defectQuantity, String title,
                        String problemDescription) {
    }

    // 트랜잭션 없음: Claude 호출(수 초) 동안 DB 커넥션을 잡지 않는다 (findWithRefsById가 참조를 함께 읽음)
    public Draft draft() {
        if (apiKey.isBlank()) {
            throw new ResponseStatusException(HttpStatus.SERVICE_UNAVAILABLE, "ANTHROPIC_API_KEY가 설정되지 않아 테스트 사례를 만들 수 없습니다.");
        }
        Long seedId = qualityCaseRepository.findRandomResolvedId()
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.CONFLICT, "소재로 쓸 해결 사례가 없습니다."));
        QualityCase seed = qualityCaseRepository.findWithRefsById(seedId).orElseThrow();
        Written written = write(seed);

        ThreadLocalRandom random = ThreadLocalRandom.current();
        int production = random.nextInt(6, 100) * 50;
        return new Draft(seed.getProduct().getId(), seed.getManufacturingProcess().getId(),
                seed.getEquipment() == null ? null : seed.getEquipment().getId(),
                "SYN-L-DEMO-" + random.nextInt(10000, 100000),
                LocalDateTime.now().truncatedTo(ChronoUnit.MINUTES),
                truncate(written.defectType(), 50), production, random.nextInt(1, production / 10),
                truncate(written.title(), 200), written.problemDescription());
    }

    private Written write(QualityCase seed) {
        String prompt = PROMPT.formatted(seed.getManufacturingProcess().getName(), seed.getProduct().getName(),
                seed.getDefectType(), seed.getProblemDescription());
        // 거절되면 서버가 다른 모델로 자동 재시도 (fallbacks: default)
        StructuredMessageCreateParams<Written> params = MessageCreateParams.builder()
                .model(MODEL)
                .maxTokens(4000L)
                .addBeta("server-side-fallback-2026-07-01")
                .fallbacks(BetaFallbacksParam.ofDefault())
                .addUserMessage(prompt)
                .outputConfig(Written.class, BetaOutputConfig.Effort.LOW)
                .build();
        try {
            StructuredMessage<Written> message = client().beta().messages().create(params);
            log.info("테스트 사례 작성 seedId={}, stopReason={}, usage={}", seed.getId(), message.stopReason(), message.usage());
            return message.content().stream()
                    .flatMap(block -> block.text().stream())
                    .findFirst()
                    .orElseThrow(() -> new IllegalStateException("응답에 본문이 없습니다. stopReason=" + message.stopReason()))
                    .text();
        } catch (AnthropicException | IllegalStateException e) {
            log.error("테스트 사례 작성 실패 seedId={}", seed.getId(), e);
            throw new ResponseStatusException(HttpStatus.SERVICE_UNAVAILABLE, "테스트 사례 작성에 실패했습니다: " + e.getMessage(), e);
        }
    }

    // 첫 호출 때 만든다 (키가 없을 때 기동을 막지 않게)
    private AnthropicClient client() {
        if (client == null) {
            synchronized (this) {
                if (client == null) client = AnthropicOkHttpClient.builder().apiKey(apiKey).build();
            }
        }
        return client;
    }

    private static String truncate(String text, int max) {
        return text.length() <= max ? text : text.substring(0, max);
    }
}
