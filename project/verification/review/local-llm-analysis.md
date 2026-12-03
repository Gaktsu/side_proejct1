# 코드 검토 체크리스트 (로컬 LLM 분석)

- 목적: 모든 코드를 읽지 않고, 설계 의도·데이터 흐름에 필요한 핵심 코드만 직접 확인
- 범위: main(3676ad0)의 AnalysisWorker LLM 단계·LlmClient, 작성 2026-12-01 (구현은 PR #15·16, 검색·후보 단계는 `lld2-analysis-candidates.md`에서 다룸)
- 코드 링크를 누르면 해당 파일·행으로 이동 (행 번호는 작성 시점 기준)
- 근거: 요구사항·설계 문서 없음(설계 승인 생략, 2026-11-28) → `CLAUDE.md` "로컬 LLM 분석" 항목
- 우선순위: **필수**(설계 결정 보장 여부) / **중요**(경계 상황 정합성) / **낮음**(영향이 좁은 부가 로직)
- 추천 순서: 4-1 → 2-1 → 3-1 → 1-1 → 5-1
  - 한 스레드가 두 단계를 어떻게 번갈아 집는지(4-1)를 먼저 잡고, LLM 단계 트랜잭션(2-1), 상태 규칙(3-1) 순서로

## 1. 비즈니스 규칙과 조건 분기

### 1-1 · 중요

- [ ] [`AnalysisWorker.java:146`][1] `buildPrompt` + `:48` `LLM_SYSTEM`

**역할** — 신규 문제(쿼리 텍스트) + 유효 후보 top-5(문서 텍스트)로 LLM 입력을 만든다

**확인**

1. 150행 `invalidReason == null`만 → 삭제·미해결·옛 버전 후보는 LLM 근거에서 빠진다. 판정은 검색 단계 시점 기준이라, 그 뒤에 후보 사례가 삭제돼도 그대로 들어간다(분 단위 차이, 허용)
2. 151행 Qdrant 순위로 정렬 후 5건(47행). 입력은 평소 약 1,300토큰, 최대 약 6,144토큰(신규 문제 1건 + 후보 5건, 각 1,024). `num_ctx`(LlmClient 49행)는 입력 + 출력 합계라 8192로 둔다(2026-12-03, 이전 4096) → 후보 수나 문서 상한을 늘리면 함께 다시 계산. 길이 검사는 없다
3. 신규 문제는 `toQueryText`(원인·조치 없음), 근거는 `toText`(원인·조치 포함) → 임베딩과 같은 텍스트 형식
4. "원인을 확정하지 말라", "배제된 내용은 후보로 쓰지 말라"는 프롬프트로만 지킨다(부정 조건은 임베딩이 못 가리는 부분). 코드로 검증하는 곳은 없음

**잘못되면**

- 걸러야 할 후보가 근거로 들어가 엉뚱한 원인 후보
- 입력이 잘려 뒤쪽 사례가 무시됨

**근거**

- [`AnalysisWorkerTest.후보가_준비되면_유효_후보로_LLM을_불러_결과를_저장하고_COMPLETED`][2](LlmClient mock)
- 응답 품질은 **수동 확인 필요**

## 2. 트랜잭션과 데이터 정합성

### 2-1 · 필수

- [ ] [`AnalysisWorker.java:131`][3] `summarize`

**역할** — 프롬프트 생성(트랜잭션 안) → LLM 호출(트랜잭션 밖) → 결과 + COMPLETED(한 트랜잭션)

**확인**

1. 132행 프롬프트를 트랜잭션 안에서 만드는 이유: 후보의 사례·제품·공정을 지연 로딩으로 읽기 때문. 처리기 스레드에는 open-in-view가 없다
2. 135행 LLM 호출(1~3분)이 트랜잭션 밖 → 그동안 DB 커넥션을 쥐지 않는다
3. 137~142행: `Analysis.complete`(Analysis.java 58행)가 ANALYZING일 때만 값을 넣는다. 3개 결과 필드와 상태가 같은 dirty checking 커밋 → 결과만 있고 상태가 ANALYZING인 행이 생기지 않음
4. 후보는 지우지 않는다 → LLM이 실패해 FAILED여도 조회하면 후보는 보인다(130행 주석)

**잘못되면**

- LLM 대기 동안 커넥션 풀 고갈
- 결과 일부만 저장된 채 재기동 후 다시 처리

**근거** — [`AnalysisWorkerTest.LLM_실패시_FAILED이고_후보는_남는다`][4] (중간 종료는 테스트 없음)

**열린 질문** — 3번 `complete`는 조건부 UPDATE가 아니라 "읽고 → 엔티티에서 상태 확인 → 커밋"이라 잠금이 없다. 지금은 ANALYZING 중 분석을 바꾸는 경로가 없어(재요청은 `isInProgress`로 409) 문제없음. 다른 경로가 생기면 조건부 UPDATE로 바꿀지

## 3. 상태 전환

### 3-1 · 필수

- [ ] [`AnalysisRepository.java:43`][5] `findNextRunnable`, `:63` `resetInterrupted` + [`AnalysisStatus.java:21`][6] `isInProgress`

**역할** — CANDIDATES_READY → ANALYZING → COMPLETED/FAILED 단계 추가, 기동 시 ANALYZING → CANDIDATES_READY

**확인**

1. `isInProgress`에 CANDIDATES_READY·ANALYZING이 들어감 → LLM 대기·실행 중 재요청은 409. 빠지면 재요청이 분석을 지우고(LLD 2 체크리스트 2-2) 처리기는 사라진 분석을 처리하게 된다
2. 64행 복구는 "그 단계의 시작 상태"로 되돌림 → 후보는 그대로 두고 LLM만 다시. 후보 저장과 상태가 한 트랜잭션(LLD 2 체크리스트 2-1)이라 CANDIDATES_READY면 후보가 다 있다
3. NO_CANDIDATES는 LLM을 부르지 않는 종료 상태(유효 후보 0건이면 근거 없이 지어낼 수밖에 없으므로)

**잘못되면**

- 재기동 후 ANALYZING에 영영 머묾
- LLM 처리 중 재요청이 기존 분석을 지움

**근거**

- [`AnalysisWorkerTest.기동시_LLM_분석중이던_분석은_CANDIDATES_READY로_되돌린다`][7]
- [`기동시_검색중이던_분석은_PENDING으로_되돌린다`][8]

## 4. 비동기·동시성·재시도

### 4-1 · 필수

- [ ] [`AnalysisWorker.java:111`][9] `pollOnce` + [`AnalysisRepository.java:43`][5] `findNextRunnable`

**역할** — 한 스레드가 PENDING(검색)과 CANDIDATES_READY(LLM) 중 하나를 선점해 **한 단계만** 처리하고 돌아온다

**확인**

1. 44~45행: PENDING을 먼저 찾고 없을 때만 CANDIDATES_READY → 검색(수 초)이 LLM 대기열(건당 수 분) 뒤에서 기다리지 않는다. 단, **이미 실행 중인** LLM 호출은 끊지 못하므로 새 요청은 최대 한 건의 LLM 시간(약 1.5~2.5분)만큼 기다릴 수 있다
2. 한 번에 한 단계 → 검색이 끝난 분석도 다음 폴링에서 다시 우선순위 판단을 거친다(그사이 들어온 PENDING이 먼저)
3. 117행 선점이 `from` 상태를 조건으로 → 같은 분석을 두 번 처리하지 않음
4. 121~124행 어느 단계든 예외면 그 단계 상태(`running`)를 조건으로 FAILED. 재시도 없음(사람이 기다리는 작업이라 다시 요청하게 함)
5. LLM은 이 스레드에서 직렬 → 동시에 여러 LLM 호출이 Ollama로 가지 않는다(CPU 노트북 전제)

**잘못되면**

- 새 분석 요청이 앞선 LLM 여러 건 뒤에서 수 분씩 대기
- 예외가 새어 나가 처리기가 멈춤(100행 `pollSafely`가 막음)

**근거**

- [`AnalysisWorkerTest.PENDING_검색이_LLM_대기보다_먼저_처리된다`][10]
- [`19-analysis-worker.md`][11](검색 단계만 그려짐, LLM 단계는 다이어그램 없음)

## 5. 외부 연동과 실패 처리

### 5-1 · 중요

- [ ] [`LlmClient.java:43`][12] `analyze`

**역할** — Ollama `/api/chat`에 JSON 스키마(`format`)로 출력을 강제하고 그대로 파싱

**확인**

1. 21행 응답 대기 10분: CPU 측정값(107~188초)의 약 3배 상한. Qdrant(5초)와 달리 길게 둔 이유는 생성 시간 자체가 길어서. 이 시간 동안 분석 처리기 전체가 멈춘다(4-1)
2. 기동 시 호출하지 않음 → Ollama가 꺼져 있으면 LLM 단계만 FAILED, 검색·후보는 정상
3. 54~56행 파싱 실패는 원문을 메시지에 넣어 `error_message`(TEXT)에 남긴다. `format`이 있어도 2.4B 모델은 스키마를 어길 수 있다
4. `response`나 `message()`가 null이면 NPE → 그래도 `pollOnce`가 잡아 FAILED

**잘못되면** — Ollama가 응답 없이 멈추면 10분간 새 분석이 전부 대기

**근거** — 테스트는 `LlmClient`를 mock → **실제 Ollama 연동은 수동 확인 필요** (화면 확인 3번 항목에서 확인함)

---

## 제외한 코드

- [`LlmAnalysisResult.java`][13]: record
- [`Analysis.java`][14] AI 결과 필드(39~51행): V1에 이미 있던 컬럼, `@JdbcTypeCode(JSON)` 매핑만
- `AnalysisService`의 화면용 `GET /api/quality-cases/{id}/analysis`: 조회만
- 검색·후보 저장 단계(`process`, `invalidReason`): `lld2-analysis-candidates.md`

<!-- 링크 -->
[1]: ../../src/main/java/com/iot/project/Analysis/AnalysisWorker.java#L146
[2]: ../../src/test/java/com/iot/project/Analysis/AnalysisWorkerTest.java#L175
[3]: ../../src/main/java/com/iot/project/Analysis/AnalysisWorker.java#L131
[4]: ../../src/test/java/com/iot/project/Analysis/AnalysisWorkerTest.java#L206
[5]: ../../src/main/java/com/iot/project/Analysis/AnalysisRepository.java#L43
[6]: ../../src/main/java/com/iot/project/Analysis/AnalysisStatus.java#L21
[7]: ../../src/test/java/com/iot/project/Analysis/AnalysisWorkerTest.java#L157
[8]: ../../src/test/java/com/iot/project/Analysis/AnalysisWorkerTest.java#L148
[9]: ../../src/main/java/com/iot/project/Analysis/AnalysisWorker.java#L111
[10]: ../../src/test/java/com/iot/project/Analysis/AnalysisWorkerTest.java#L192
[11]: ../diagrams/19-analysis-worker.md
[12]: ../../src/main/java/com/iot/project/llm/LlmClient.java#L43
[13]: ../../src/main/java/com/iot/project/llm/LlmAnalysisResult.java
[14]: ../../src/main/java/com/iot/project/Analysis/Analysis.java
