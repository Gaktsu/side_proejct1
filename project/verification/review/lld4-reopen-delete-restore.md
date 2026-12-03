# 코드 검토 체크리스트 (LLD 4 해결 취소·논리 삭제·복구·검색 노출)

- 목적: 모든 코드를 읽지 않고, 설계 의도·데이터 흐름에 필요한 핵심 코드만 직접 확인
- 범위: main(3676ad0)의 reopen·delete·restore·SearchVisibilityWorker, 작성 2026-12-01 (구현은 PR #10)
- 코드 링크를 누르면 해당 파일·행으로 이동 (행 번호는 작성 시점 기준)
- 근거: 요구사항 파일 없음 → `설계/LLD 정합화/LLD4 기반 설계 구체화/LLD4 설계 확정안.md`, `docs/lld/LLD_04_품질사례_해결취소_논리삭제_복구.md`
- 우선순위: **필수**(LLD 결정 사항 보장 여부) / **중요**(경계 상황 정합성) / **낮음**(영향이 좁은 부가 로직)
- 추천 순서: 4-1 → 5-1 → 1-1 → 2-1 → 1-2 → 3-1
  - 노출 값을 정하는 처리기(4-1)와 그 값을 Qdrant에 거는 조건(5-1)이 이 설계의 중심이라 먼저. 요청 쪽(1-1·2-1)은 "노출 job을 남기는가"만 보면 된다

## 1. 비즈니스 규칙과 조건 분기

### 1-1 · 필수

- [ ] [`QualityCaseService.java:159`][1] `reopen`

**역할** — RESOLVED → OPEN, 원인·조치·결과 NULL, 직전 값은 revision, 버전+1, 노출 job

**LLD** — LLD 4 확정안 "reopen = 원인·조치·결과 NULL + revision + 버전+1"

**확인**

1. 버전을 올리는 이유: 진행 중이던 인덱싱 job(옛 버전)을 처리기가 SUPERSEDED로 넘기게 하고, Qdrant의 옛 벡터가 `sourceVersion` 대조로 다시 노출되지 않게 함 (LLD 1 체크리스트 1-1과 연결)
2. 164행 revision 저장이 165행 `reopen()`보다 먼저 → 지워지기 전 원인·조치가 이력에 남는다. 이력이 유일한 원인 기록 보존처
3. 인덱싱 job은 만들지 않음(OPEN은 적재 대상 아님). 노출 job(166행)만 → 처리기가 false로 내린다
4. 재해결하면 버전이 또 올라가 새 벡터가 적재된다. 취소 전 벡터는 버전이 달라 재사용되지 않는다

**잘못되면**

- 취소한 사례가 계속 유사 사례로 나옴
- 취소 전 원인이 사라져 되돌릴 근거 없음

**근거**

- [`QualityCaseControllerTest.해결_취소시_OPEN_원인조치결과_비움_이력_버전증가_노출job`][2]
- [`14-quality-case-reopen.md`][3]

### 1-2 · 중요

- [ ] [`QualityCaseService.java:146`][4] `restore`

**역할** — `deleted_at` NULL, 상태·버전은 삭제 전 그대로, 노출 job

**LLD** — LLD 4 확정안 "복구 때 벡터 재사용"

**확인**

1. 147행은 `getQualityCaseForUpdate`가 아니라 `findByIdForUpdate` 직접 호출 → 삭제된 사례를 읽을 수 있는 유일한 쓰기 경로. 다른 메서드는 240행 helper가 삭제된 사례를 404로 거른다
2. 버전을 올리지 않음 → 삭제 중에도 올려 둔 벡터(LLD 1 체크리스트 1-1의 3번)의 `sourceVersion`이 그대로 맞아 노출 job이 true로 돌린다. 재임베딩 없음

**잘못되면** — 복구해도 검색에 안 나옴(버전이 올라가면 옛 벡터가 맞지 않고 새 job도 없음)

**근거**

- [`QualityCaseControllerTest.삭제된_사례_복구시_삭제전_상태_그대로_200_노출job_추가`][5]
- [`삭제된_사례는_다시_삭제_수정_해결_취소_이력_모두_404`][6]
- [`15-quality-case-restore.md`][7]

## 2. 트랜잭션과 데이터 정합성

### 2-1 · 필수

- [ ] [`QualityCaseService.java:138`][8] `delete`

**역할** — OPEN·RESOLVED 모두 `deleted_at` 기록(물리 삭제 아님), 상태·버전 유지, 노출 job

**LLD** — LLD 4 확정안 "논리 삭제, 버전 유지"

**확인**

1. 상태 변경과 노출 job이 같은 트랜잭션 → 커밋되면 반드시 Qdrant 반영 대상이 생긴다
2. OPEN이어도 노출 job을 남김(136행 주석): RESOLVED → reopen → 삭제 순서에서, reopen의 false 반영이 아직이면 옛 포인트가 true로 남아 있을 수 있다
3. 행 잠금(139행)으로 같은 사례의 resolve·수정과 줄 선다

**잘못되면** — 삭제한 사례가 Qdrant에 true로 남음 → MySQL 대조(삭제 제외)가 막아 주지만 결과가 10개 미만으로 줄어든 채 고정

**근거**

- [`QualityCaseControllerTest.품질사례_삭제시_행은_남고_deleted_at과_노출job_기록`][9]
- [`RESOLVED_품질사례도_삭제되고_상태와_버전은_유지`][10]
- [`05-quality-case-delete.md`][11]

## 3. 상태 전환

### 3-1 · 낮음

- [ ] [`SearchVisibilityJobRepository.java`][12] `claim`·`complete`·`fail`·`resetProcessing`(35~50행)

**역할** — 노출 job 상태 PENDING → PROCESSING → COMPLETED/FAILED, 기동 시 PROCESSING → PENDING

**확인** — IndexingJobRepository와 같은 조건부 UPDATE 패턴(LLD 1 체크리스트 3-1). 노출 job은 실행 시점에 값을 다시 정하므로(4-1) 몇 번 다시 돌아도 결과가 같다 → 복구가 단순 PENDING 되돌리기로 충분

**근거** — [`SearchVisibilityWorkerTest.기동시_처리중이던_job은_PENDING으로_되돌린다`][13]

## 4. 비동기·동시성·재시도

### 4-1 · 필수

- [ ] [`SearchVisibilityWorker.java:114`][14] `process` + 클래스 구조(20~21행 주석)

**역할** — job에 목표 값을 저장하지 않고, 실행 시점의 MySQL 상태(RESOLVED이고 미삭제)로 searchable을 정한다

**LLD** — LLD 4 확정안 "searchable은 search_visibility_job + 전용 단일 스레드만, 실행 시 MySQL 현재 상태로 결정(멱등)"

**확인**

1. 117행: 목표 값이 job이 아니라 MySQL에서 나온다 → 삭제 → 복구가 빠르게 이어져 job 2개가 쌓여도, 둘 다 "지금 상태"를 반영하므로 마지막 결과가 맞다
2. searchable을 쓰는 스레드가 이것 하나뿐(IndexingWorker의 upsert는 항상 false) → 두 스레드가 true/false를 서로 덮는 경합이 없다
3. 116행 `findById`는 삭제된 사례도 읽는다(삭제 여부를 판단해야 하므로)
4. 스레드 간 순서 예: 노출 스레드가 MySQL에서 "RESOLVED v3"를 읽은 직후, 요청 스레드가 수정해 v4가 되고, 인덱싱 스레드가 v4 포인트를 false로 upsert → 노출 스레드의 `setSearchable(true, 3)`은 포인트가 v4라 0건 갱신(5-1) → 뒤이은 v4 노출 job이 true로. 옛 버전이 true가 되는 순간이 없다
5. 재시도는 IndexingWorker와 같은 구조(97~111행), 최종 실패면 FAILED → 검색은 MySQL 대조가 계속 거른다

**잘못되면** — 삭제·취소한 사례가 검색에 남거나, 복구한 사례가 영영 안 나옴

**근거**

- [`SearchVisibilityWorkerTest.job이_여러개여도_각자_실행시점의_MySQL_상태로_반영`][15]
- [`RESOLVED이고_삭제_안됐으면_현재_버전일때만_true`][16]
- [`삭제된_RESOLVED는_false`][17]
- [`OPEN은_false`][18]
- [`16-search-visibility-worker.md`][19] (4번의 스레드 교차는 테스트 없음, 구조로 확인)

## 5. 외부 연동과 실패 처리

### 5-1 · 필수

- [ ] [`QdrantClient.java:91`][20] `setSearchable`

**역할** — id 대신 필터(`has_id` + true일 때만 `sourceVersion` 일치)로 payload를 갱신

**LLD** — LLD 4 확정안 "true는 payload sourceVersion = 현재 버전일 때만"

**확인**

1. 94~96행: true일 때만 버전 조건을 붙인다. false는 버전과 무관하게 내린다
2. id로 지정하면 포인트가 없을 때 Qdrant가 오류를 내지만, 필터는 0건 갱신으로 끝난다 → OPEN 상태로 삭제된 사례(한 번도 적재 안 됨)의 노출 job이 실패·재시도로 빠지지 않는다
3. `wait=true` → 응답이 오면 반영 완료. job COMPLETED가 실제 반영보다 앞서지 않는다

**잘못되면**

- 옛 버전 벡터가 true가 되어 수정 전 내용으로 검색됨
- 포인트 없는 사례마다 FAILED가 쌓임

**근거**

- `QdrantClientTest`(실제 Qdrant)
- [`SearchVisibilityWorkerTest.RESOLVED이고_삭제_안됐으면_현재_버전일때만_true`][16]

---

## 제외한 코드

- [`QualityCase.java`][21] `reopen`·`delete`·`restore`·`isDeleted`: 필드 대입
- [`SearchVisibilityJob.java`][22]: 사례 참조 + PENDING 생성만
- 삭제된 사례 404 처리(`getQualityCase`·`getQualityCaseForUpdate` 235~244행): 조건이 코드에 그대로 보임
- [`V3__soft_delete_and_search_visibility.sql`][23]: `deleted_at` 컬럼과 job 테이블 추가만, 엔티티와는 `ddl-auto=validate`가 대조
- `QualityCaseNotDeletedException` 등 예외 클래스

<!-- 링크 -->
[1]: ../../src/main/java/com/iot/project/QualityCase/QualityCaseService.java#L159
[2]: ../../src/test/java/com/iot/project/QualityCase/QualityCaseControllerTest.java#L267
[3]: ../diagrams/14-quality-case-reopen.md
[4]: ../../src/main/java/com/iot/project/QualityCase/QualityCaseService.java#L146
[5]: ../../src/test/java/com/iot/project/QualityCase/QualityCaseControllerTest.java#L235
[6]: ../../src/test/java/com/iot/project/QualityCase/QualityCaseControllerTest.java#L219
[7]: ../diagrams/15-quality-case-restore.md
[8]: ../../src/main/java/com/iot/project/QualityCase/QualityCaseService.java#L138
[9]: ../../src/test/java/com/iot/project/QualityCase/QualityCaseControllerTest.java#L176
[10]: ../../src/test/java/com/iot/project/QualityCase/QualityCaseControllerTest.java#L189
[11]: ../diagrams/05-quality-case-delete.md
[12]: ../../src/main/java/com/iot/project/IndexingJob/SearchVisibilityJobRepository.java
[13]: ../../src/test/java/com/iot/project/IndexingJob/SearchVisibilityWorkerTest.java#L113
[14]: ../../src/main/java/com/iot/project/IndexingJob/SearchVisibilityWorker.java#L114
[15]: ../../src/test/java/com/iot/project/IndexingJob/SearchVisibilityWorkerTest.java#L85
[16]: ../../src/test/java/com/iot/project/IndexingJob/SearchVisibilityWorkerTest.java#L53
[17]: ../../src/test/java/com/iot/project/IndexingJob/SearchVisibilityWorkerTest.java#L64
[18]: ../../src/test/java/com/iot/project/IndexingJob/SearchVisibilityWorkerTest.java#L75
[19]: ../diagrams/16-search-visibility-worker.md
[20]: ../../src/main/java/com/iot/project/qdrant/QdrantClient.java#L91
[21]: ../../src/main/java/com/iot/project/QualityCase/QualityCase.java
[22]: ../../src/main/java/com/iot/project/IndexingJob/SearchVisibilityJob.java
[23]: ../../src/main/resources/db/migration/V3__soft_delete_and_search_visibility.sql
