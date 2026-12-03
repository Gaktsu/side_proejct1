# 코드 검토 체크리스트 (LLD 1 해결·수정·인덱싱)

- 목적: 모든 코드를 읽지 않고, 설계 의도·데이터 흐름에 필요한 핵심 코드만 직접 확인
- 범위: main(3676ad0)의 resolve·RESOLVED 수정·IndexingWorker, 작성 2026-12-01 (구현은 PR #9, 이후 PR #10에서 노출 job 연결이 추가됨)
- 코드 링크를 누르면 해당 파일·행으로 이동 (행 번호는 작성 시점 기준)
- 근거: 요구사항 파일 없음(LLD 1은 요구사항 스킬 도입 전) → `설계/LLD 정합화/LLD1 기반 설계 구체화/LLD1 설계 확정안.md`, `docs/lld/LLD_01_품질사례_등록_해결_수정_인덱싱.md`
- "인덱싱" = 임베딩 + Qdrant upsert
- 우선순위: **필수**(LLD 결정 사항 보장 여부) / **중요**(경계 상황 정합성) / **낮음**(영향이 좁은 부가 로직)
- 추천 순서: 4-1 → 2-1 → 1-1 → 3-1 → 2-2 → 4-2 → 5-1 → 2-3
  - 처리기 흐름(4-1)을 먼저 잡고, 처리기가 기대는 "요청 트랜잭션이 남기는 것"(2-1·1-1), 상태 전환 규칙(3-1) 순서로 본다

## 1. 비즈니스 규칙과 조건 분기

### 1-1 · 필수

- [ ] [`IndexingWorker.java:133`][1] `process` 버전 비교 2회(138행, 158행)

**역할** — 옛 버전 job을 처리하지 않고 SUPERSEDED로 넘긴다. RESOLVED 수정 중에도 job을 막지 않는다는 결정(LLD 1 3-C.2 잠정 정책 변경)이 이 두 비교에 기댄다

**LLD** — LLD 1 확정안 "RESOLVED 수정은 진행 중 job이 있어도 허용, 처리기가 버전 비교로 건너뜀"

**확인**

1. 138행은 임베딩 **전**, 158행은 임베딩 **후·upsert 직전**에 비교한다. 임베딩이 수 초 걸리는 사이에 수정 요청 스레드가 `source_version`을 올릴 수 있어서 두 번 본다
2. 158행은 엔티티가 아니라 `findSourceVersionById`(JPQL 값 조회)로 DB 값을 새로 읽는다. 136행 엔티티를 다시 보면 영속성 컨텍스트의 옛 값을 보게 된다
3. 삭제 여부는 보지 않는다(157행 주석): 삭제된 사례도 벡터를 올려 두고 노출은 SearchVisibilityWorker가 정한다(LLD 4 복구 때 재사용)
4. 158행과 163행 upsert 사이는 여전히 틈이 있다. 그 사이에 수정되면 옛 버전 벡터가 올라가지만, upsert는 항상 `searchable=false`이고 새 버전 job이 뒤에서 덮어쓰며, 검색은 MySQL 버전 대조로 다시 거른다 → 3중으로 막힘

**잘못되면**

- 수정 전 내용의 벡터가 검색에 나옴
- 수정이 계속 409로 막힘(버전 비교 대신 진행 중 job으로 막았을 경우)

**근거**

- [`IndexingWorkerTest.처리_전에_사례가_수정된_옛_job은_SUPERSEDED_임베딩_안함`][2]
- [`임베딩_도중에_사례가_수정되면_upsert_안하고_Qdrant는_SUPERSEDED`][3]
- 다이어그램 [`13-indexing-worker.md`][4]

## 2. 트랜잭션과 데이터 정합성

### 2-1 · 필수

- [ ] [`QualityCaseService.java:173`][5] `resolve` + `:189` `checkDocumentLength`

**역할** — RESOLVED 전환 + `source_version`+1 + `indexing_job`(PENDING/WAITING)을 한 트랜잭션으로 기록하고 바로 200

**LLD** — LLD 1 확정안 "resolve는 한 트랜잭션에서 RESOLVED + 버전+1 + indexing_job, 임베딩은 트랜잭션 밖"

**확인**

1. 174행 `getQualityCaseForUpdate`(행 잠금)가 동시 resolve를 줄 세운다 → 뒤 요청은 앞 커밋 후 175행에서 RESOLVED를 보고 409
2. 토큰 검사(184행)가 job 저장(185행)보다 먼저, 같은 트랜잭션 안. 초과면 예외 → 상태·버전 변경도 롤백. 비동기 처리 중에 초과가 나면 "해결됐는데 영영 검색 안 됨"이 되므로 동기로 앞당긴 것(188행 주석)
3. 192~196행: 토큰 초과(400)와 토크나이저 자체 실패(503 `TokenCheckUnavailableException`)를 나눈다. 모델 파일이 없어도 resolve가 500이 아니라 503
4. 이 메서드는 임베딩을 하지 않는다 → 응답 시간에 임베딩(수 초)이 들어가지 않음. 단, 토크나이저 첫 로딩은 잠금을 쥔 채 일어난다
5. `ChangeRequestService.approve`도 이 메서드를 같은 트랜잭션으로 부른다 (로그인·승인 체크리스트 2-1)

**잘못되면**

- job 없이 RESOLVED만 커밋 → 영영 검색 안 됨
- 토큰 초과 사례가 RESOLVED로 남음

**근거**

- [`QualityCaseResolveTest.해결시_200_RESOLVED_버전1_job_대기_임베딩은_안함`][6]
- [`토큰_상한_초과시_400_job_없음`][7]
- [`QualityCaseResolveConcurrencyTest.같은_사례_동시_해결시_하나만_200_나머지는_409_job도_하나`][8]
- [`11-quality-case-resolve.md`][9]

### 2-2 · 필수

- [ ] [`QualityCaseService.java:95`][10] `update`의 RESOLVED 분기(112~122행)

**역할** — RESOLVED 수정은 상태를 유지하고, 직전 값을 `quality_case_revision`에 남긴 뒤 새 버전 + 새 job

**LLD** — LLD 1 확정안 "RESOLVED 수정은 상태 그대로 허용, 직전 값은 revision"

**확인**

1. 116행 revision 저장이 117행 `revise`(값 교체·버전+1)보다 **먼저** → 바뀌기 전 값과 바뀌기 전 버전이 들어간다
2. 토큰 검사(121행) → job 저장(122행) 순서는 resolve와 같음. 실패하면 revision까지 롤백
3. 112행 `requireApprover`는 로그인 도입 때 추가된 권한 검사(로그인·승인 체크리스트 1-2)
4. revision의 UNIQUE(사례, version)(V2 45행)가 같은 버전 이력이 두 번 쌓이는 것을 막는 안전망. 행 잠금(96행)으로 실제로는 걸리지 않음

**잘못되면**

- 이력에 수정 후 값이 남음
- 버전이 그대로라 처리기가 옛 job을 SUPERSEDED로 넘기지 못함

**근거**

- [`QualityCaseResolveTest.해결된_사례_수정시_직전값은_이력에_버전2_새_job`][11]
- [`08-quality-case-update.md`][12]

### 2-3 · 낮음

- [ ] [`src/main/resources/db/migration/V2__indexing_job_and_revision.sql`][13]

**역할** — `source_version`(기본 0), `indexing_job`(UNIQUE 사례+버전), `quality_case_revision`

**확인** — `uk_indexing_job_case_version`(18행)이 "버전당 job 하나"를 보장 → 목록 조회의 현재 버전 job JOIN이 행을 늘리지 않는다(`QualityCaseRepository` 29행 주석이 여기에 기댐)

## 3. 상태 전환

### 3-1 · 필수

- [ ] [`IndexingJobRepository.java`][14] 조건부 UPDATE 전체(67~107행 default 메서드)

**역할** — 임베딩·Qdrant 두 단계 상태를 "현재가 from일 때만" 바꾼다. 선점·완료·실패·SUPERSEDED·복구가 모두 이 규칙

**LLD** — LLD 1 확정안 "embedding PENDING / qdrant WAITING"

**확인**

1. `completeEmbedding`(36~41행 쿼리)은 임베딩 COMPLETED와 Qdrant WAITING→PENDING을 **한 UPDATE**로 → 중간 종료로 "임베딩 완료인데 Qdrant WAITING"이 남지 않는다
2. 최종 실패 시 `failEmbedding`·`failQdrant`를 둘 다 호출(Worker 127~128행). 조건부라 PROCESSING인 단계만 FAILED → 어느 단계에서 실패했는지 따로 기억하지 않아도 된다
3. `resetProcessing`(105행)은 두 단계 모두 PROCESSING→PENDING. Qdrant 단계만 PENDING으로 돌아가면 `process(embeddingPhase=false)` → 벡터를 보존하지 않으므로 다시 임베딩한다(132행 주석)

**잘못되면**

- 임베딩 완료 후 종료 시 Qdrant 단계가 WAITING에 머물러 영영 처리 안 됨
- 성공한 단계까지 FAILED로 덮임

**근거**

- [`IndexingWorkerTest.임베딩_실패시_FAILED_Qdrant는_WAITING`][15]
- [`Qdrant_실패시_임베딩은_COMPLETED_Qdrant는_FAILED`][16]
- [`기동시_처리중이던_단계는_PENDING으로_되돌린다`][17]

## 4. 비동기·동시성·재시도

### 4-1 · 필수

- [ ] [`IndexingWorker.java:58`][18] `start` → `:88` `pollOnce` → `:110` `attempt`

**역할** — 단일 스레드 `ScheduledExecutorService`로 폴링 → 선점 → 시도 → 실패 시 같은 실행기에 재시도 예약

**LLD** — LLD 1 확정안 "단일 스레드, 재시도 최초 포함 5회·메모리 카운트, 기동 시 PROCESSING→PENDING"

**확인**

1. 폴링(63행)과 재시도 예약(121행)이 **같은 단일 스레드 실행기** → 임베딩은 이 처리기 안에서 한 번에 하나
2. 실패하면 job을 PROCESSING으로 둔 채 반환(109행 주석) → 그동안 `findNextRunnable`(PENDING만)에 안 잡혀 다른 job이 먼저 처리된다. 재시도 횟수는 메모리(`attempt` 인자)라 재기동하면 1회차부터 다시
3. 77행 `pollSafely`가 예외를 삼키는 이유: `scheduleWithFixedDelay`는 예외가 나가면 이후 실행을 조용히 멈춘다. 재시도 쪽은 `attemptSafely`(101행)가 같은 역할
4. 95행 선점 실패(다른 누군가 먼저 바꿈)여도 `true` 반환 → 다음 job으로 계속. 인스턴스 1대 전제라 실제로는 일어나지 않음(24행 ponytail 주석)
5. 117행: 토큰 초과만 재시도하지 않는다

**잘못되면**

- 한 번 예외로 처리기가 멈춰 이후 해결 사례가 전부 검색 안 됨(로그도 없이)
- 실패 job 하나가 대기열을 막음

**근거**

- 재시도 간격·횟수는 테스트에서 끔(`retry-delays-seconds` 비움) → **수동 확인 필요** (Qdrant를 끄고 resolve → 로그의 회차·대기 초 확인)
- [`13-indexing-worker.md`][4]

### 4-2 · 중요

- [ ] [`IndexingWorker.java:166~169`][19] `completeQdrant` + 노출 job 저장 트랜잭션

**역할** — upsert는 항상 `searchable=false`라 노출 job이 있어야 검색에 나온다. 완료 기록과 노출 job을 한 트랜잭션으로 묶는다

**LLD** — LLD 4 확정안 "임베딩 스레드의 upsert는 항상 false, completeQdrant와 같은 트랜잭션에서 visibility job 추가"

**확인**

1. upsert(163행) 뒤·커밋 전에 종료되면 Qdrant 단계가 PROCESSING으로 남음 → 기동 시 PENDING → 다시 임베딩·upsert·노출 job. 노출 job이 빠지는 경로가 없다
2. 같은 버전으로 다시 upsert하면 이미 true였던 포인트가 잠시 false가 됐다가 노출 job으로 돌아온다 (그 사이 검색에서 빠짐, 허용 범위)

**잘못되면** — 해결했는데 검색에 안 나옴(포인트는 있는데 searchable=false로 고정)

**근거**

- [`IndexingWorkerTest.성공시_임베딩후_버전과_함께_upsert_둘다_COMPLETED`][20]
- [`삭제된_사례도_버전이_같으면_upsert하고_노출job을_남긴다`][21] (중간 종료는 테스트 없음, 구조로 확인)

## 5. 외부 연동과 실패 처리

### 5-1 · 중요

- [ ] [`QdrantClient.java:69`][22] `ensureReady` + `:80` `upsert`

**역할** — 첫 호출 때 컬렉션 확인(1024/Cosine), upsert는 payload `sourceVersion`과 `searchable=false`를 함께 덮어씀

**LLD** — LLD 1 확정안 "Qdrant payload sourceVersion·searchable"

**확인**

1. 기동 시 Qdrant를 부르지 않음 → Qdrant가 꺼져도 앱은 뜨고 이 호출만 실패. `collectionReady`는 성공했을 때만 true(74행) → 다음 호출에서 재확인
2. upsert는 payload 전체를 교체 → 이전에 true였어도 false가 됨. 이 동작이 "searchable을 바꾸는 곳은 SearchVisibilityWorker 하나"(79행 주석)의 전제
3. 타임아웃 연결 2초·응답 5초(22~23행) → 멈춘 Qdrant가 처리기 스레드를 붙잡지 않는다

**잘못되면** — upsert가 searchable을 true로 넣으면 삭제·취소된 사례가 노출 job보다 늦게 되살아남(스레드 간 덮어쓰기)

**근거** — `QdrantClientTest`(실제 Qdrant 필요), `QdrantDownTest`

---

## 제외한 코드

- [`IndexingJob.java`][23]: 생성자에서 현재 버전·PENDING/WAITING 지정만
- [`QualityCase.java`][24] `resolve`·`revise`: 필드 대입 + `sourceVersion++`
- [`QualityCaseRevision.java`][25], [`QualityCaseRevisionResponse.java`][26], `GET /{id}/revisions`: 복사·조회만
- [`EmbeddingClient.java`][27]: 이전 검토(임베딩 통합 때) 대상. `embedLock`(71행) 영향은 LLD 2 체크리스트 4-3 참고
- [`QualityCaseDocument.java`][28]: 텍스트 조립, `QualityCaseDocumentTest`로 확인
- `findSimilar`(204행): 디버그·측정용, LLD 2 체크리스트에서 같은 MySQL 대조를 이미 다룸

<!-- 링크 -->
[1]: ../../src/main/java/com/iot/project/IndexingJob/IndexingWorker.java#L133
[2]: ../../src/test/java/com/iot/project/IndexingJob/IndexingWorkerTest.java#L113
[3]: ../../src/test/java/com/iot/project/IndexingJob/IndexingWorkerTest.java#L125
[4]: ../diagrams/13-indexing-worker.md
[5]: ../../src/main/java/com/iot/project/QualityCase/QualityCaseService.java#L173
[6]: ../../src/test/java/com/iot/project/QualityCase/QualityCaseResolveTest.java#L115
[7]: ../../src/test/java/com/iot/project/QualityCase/QualityCaseResolveTest.java#L158
[8]: ../../src/test/java/com/iot/project/QualityCase/QualityCaseResolveConcurrencyTest.java#L56
[9]: ../diagrams/11-quality-case-resolve.md
[10]: ../../src/main/java/com/iot/project/QualityCase/QualityCaseService.java#L95
[11]: ../../src/test/java/com/iot/project/QualityCase/QualityCaseResolveTest.java#L167
[12]: ../diagrams/08-quality-case-update.md
[13]: ../../src/main/resources/db/migration/V2__indexing_job_and_revision.sql
[14]: ../../src/main/java/com/iot/project/IndexingJob/IndexingJobRepository.java
[15]: ../../src/test/java/com/iot/project/IndexingJob/IndexingWorkerTest.java#L88
[16]: ../../src/test/java/com/iot/project/IndexingJob/IndexingWorkerTest.java#L101
[17]: ../../src/test/java/com/iot/project/IndexingJob/IndexingWorkerTest.java#L142
[18]: ../../src/main/java/com/iot/project/IndexingJob/IndexingWorker.java#L58
[19]: ../../src/main/java/com/iot/project/IndexingJob/IndexingWorker.java#L166-L169
[20]: ../../src/test/java/com/iot/project/IndexingJob/IndexingWorkerTest.java#L54
[21]: ../../src/test/java/com/iot/project/IndexingJob/IndexingWorkerTest.java#L73
[22]: ../../src/main/java/com/iot/project/qdrant/QdrantClient.java#L69
[23]: ../../src/main/java/com/iot/project/IndexingJob/IndexingJob.java
[24]: ../../src/main/java/com/iot/project/QualityCase/QualityCase.java
[25]: ../../src/main/java/com/iot/project/QualityCase/QualityCaseRevision.java
[26]: ../../src/main/java/com/iot/project/QualityCase/QualityCaseRevisionResponse.java
[27]: ../../src/main/java/com/iot/project/embedding/EmbeddingClient.java
[28]: ../../src/main/java/com/iot/project/QualityCase/QualityCaseDocument.java
