# 코드 검토 체크리스트 (로그인·역할·해결 승인 요청)

- 목적: 모든 코드를 읽지 않고, 설계 의도·데이터 흐름에 필요한 핵심 코드만 직접 확인
- 범위: main(3676ad0)의 SecurityConfig·CurrentUser·ChangeRequestService, 작성 2026-12-01 (구현은 PR #18)
- 코드 링크를 누르면 해당 파일·행으로 이동 (행 번호는 작성 시점 기준)
- 근거: `docs/architecture/ADR/0002-login-role-approval.md`, `CLAUDE.md` "로그인·역할" 항목
- 우선순위: **필수**(설계 결정 보장 여부) / **중요**(경계 상황 정합성) / **낮음**(영향이 좁은 부가 로직)
- 추천 순서: 1-1 → 1-2 → 2-1 → 2-2 → 3-1
  - 누가 무엇을 할 수 있는지(1-1·1-2)를 먼저 확정하고, 승인이 기존 resolve를 어떻게 감싸는지(2-1) 본다

## 1. 비즈니스 규칙과 조건 분기

### 1-1 · 필수

- [ ] [`SecurityConfig.java:28`][1] `securityFilterChain`

**역할** — 경로·메서드별 인가. MEMBER는 조회·등록·OPEN 수정·분석·검사결과·승인 요청, APPROVER만 확정 지식 변경·기준 정보 변경·승인/반려

**LLD** — ADR 0002 1·2단계

**확인**

1. 규칙은 **위에서부터 처음 맞는 것** 적용. 45~47행: 기준 정보 GET을 먼저 `authenticated`로 열고, 그 아래에서 나머지 메서드를 APPROVER로 막는다. 순서가 바뀌면 팀원이 제품 목록도 못 본다
2. 40행 `DELETE /api/quality-cases/*`는 사례 삭제만. 검사결과 삭제(`/api/inspection-results/*`)는 경로가 달라 MEMBER 허용(설계대로)
3. 여기 없는 것: RESOLVED 사례 PUT. 경로가 OPEN 수정과 같아 URL로 못 막으므로 서비스가 막는다(1-2)
4. 33·35행 `HttpStatusEntryPoint(401)` → `WWW-Authenticate` 헤더 없음 → 브라우저 기본 로그인 창이 뜨지 않음
5. STATELESS + CSRF 끔: 세션 쿠키가 없어 CSRF 대상이 아님(30행 주석). 화면이 매 요청 Basic 헤더를 보낸다

**잘못되면**

- 팀원이 resolve·삭제를 직접 호출 가능(승인 절차 우회)
- 기준 정보 조회 403으로 등록 화면이 깨짐

**근거**

- [`LoginApprovalTest.팀원은_조회와_분석요청은_되지만_확정_지식_변경과_기준정보_변경은_403`][2]
- [`로그인_없으면_401이고_브라우저_로그인창을_띄우지_않는다`][3]

### 1-2 · 필수

- [ ] [`CurrentUser.java:27`][4] `requireApprover` + [`QualityCaseService.java:112`][5] 호출

**역할** — RESOLVED 사례 수정은 APPROVER만. 인증 정보가 없는 호출(처리기 스레드 등 내부 호출)은 통과

**LLD** — ADR 0002 "RESOLVED 수정 = 확정 지식 변경"

**확인**

1. "인증 없음 = 내부 호출"이 성립하는 근거는 1-1의 `anyRequest().authenticated()` → HTTP로 들어온 요청은 여기까지 왔다면 반드시 인증돼 있다
2. 112행은 OPEN 분기(102~110행)가 끝난 **뒤** → OPEN 수정은 팀원도 가능
3. 이력 작성자 `CurrentUser.username()`(116·164행): 내부 호출이면 null → `changed_by`는 NULL 허용(V5 3행)

**잘못되면**

- 팀원이 PUT으로 확정된 원인·조치를 바꿈
- 내부 호출이 403으로 실패

**근거** — [`LoginApprovalTest.해결된_사례_수정은_팀원은_403_담당자는_되고_이력에_수정자가_남는다`][6]

## 2. 트랜잭션과 데이터 정합성

### 2-1 · 필수

- [ ] [`ChangeRequestService.java:53`][7] `approve`

**역할** — 요청 행 잠금 → PENDING 확인 → APPROVED → 같은 트랜잭션에서 기존 `QualityCaseService.resolve`

**LLD** — ADR 0002 2단계 "승인하면 그때 실제 변경"

**확인**

1. `resolve`의 `@Transactional`은 기본 전파(REQUIRED) → 바깥 트랜잭션에 합류. resolve가 예외(이미 해결 409, 토큰 400, 삭제 404)면 전체 롤백 → 요청은 PENDING 그대로(51행 주석)
2. 해결 로직을 복사하지 않고 기존 resolve를 그대로 호출 → 행 잠금·토큰 검사·인덱싱 job(LLD 1 체크리스트 2-1)이 직접 resolve와 동일
3. 잠금 순서: 요청 행(68행 `findByIdForUpdate`) → 사례 행(resolve 안). `requestResolve`는 사례 행만 잠그고 요청 행은 잠그지 않으므로 서로 반대 순서로 기다리는 교착이 없다
4. 같은 요청 동시 승인: 요청 행 잠금으로 뒤 요청은 앞 커밋 후 APPROVED를 보고 409(70행)

**잘못되면**

- resolve 실패인데 요청만 APPROVED
- 같은 요청이 두 번 승인돼 job이 두 개

**근거**

- [`LoginApprovalTest.팀원이_해결을_요청하고_담당자가_승인하면_그때_RESOLVED`][8]
- [`담당자가_반려하면_사례는_그대로이고_사유가_남으며_다시_요청할_수_있다`][9] (동시 승인은 테스트 없음, 구조로 확인)

**해결된 질문 (2026-12-03)** — 대기 요청을 둔 채 직접 해결했다가 취소하면 옛 요청이 승인될 수 있었다 → `QualityCaseService.resolve`(178~182행)가 대기 요청이 있으면 409. `approve`는 APPROVED로 먼저 바꾼 뒤 resolve를 불러 이 검사에 걸리지 않는다(순서를 되돌리면 모든 승인이 409). 근거: `LoginApprovalTest.대기중인_요청이_있으면_담당자도_직접_해결할_수_없고_반려하면_된다`

### 2-2 · 중요

- [ ] [`ChangeRequestService.java:30`][10] `requestResolve`

**역할** — 사례 행 잠금 → 미삭제·OPEN 확인 → 대기 중 요청 있으면 409 → PENDING 저장

**확인**

1. "사례당 대기 요청 1개"는 DB 제약이 아니라 사례 행 잠금(31행)으로 지킨다. `change_request`에 UNIQUE가 없음(V5) → 이 잠금을 빼면 동시 요청 두 건이 다 들어간다
2. 토큰 검사는 여기서 하지 않고 승인 때(28행 주석) → 너무 긴 요청도 PENDING으로 들어갔다가 승인 시 400으로 롤백. 팀원은 승인 전까지 모름

**잘못되면** — 같은 사례에 대기 요청이 여러 개 → 하나를 승인하면 나머지는 승인 때마다 409

**근거** — 409 경로는 `LoginApprovalTest`에서 반려 후 재요청만 확인. 동시 요청은 테스트 없음

## 3. 상태 전환

### 3-1 · 낮음

- [ ] [`ChangeRequestRepository.java:14`][11]·[`17`][12] 목록 쿼리 + [`ChangeRequestService.java:67`][13] `getPending`

**역할** — 삭제된 사례의 요청은 목록에서 숨김. 승인·반려는 PENDING일 때만

**확인** — 숨김은 목록에서만. 요청 id를 알면 삭제된 사례의 요청도 `approve`까지 가지만 resolve 안의 삭제 확인(404)으로 롤백, `reject`는 성공한다. 복구하면 다시 보인다

**근거** — [`LoginApprovalTest.삭제된_사례의_요청은_목록에서_숨긴다`][14]

---

## 제외한 코드

- `SecurityConfig.users`(54행): 코드에 둔 가상 사용자 3명, 비밀번호는 env (시연용, 사용자 결정)
- [`MeController.java`][15]: 이름·역할 반환만
- [`ChangeRequest.java`][16] `approve`·`reject`: 필드 대입
- [`ChangeRequestController.java`][17], [`ChangeRequestResponse.java`][18], [`RejectRequest.java`][19]: 위임·DTO
- [`V5__login_and_change_request.sql`][20]: 컬럼·테이블 추가만 (2-2의 "UNIQUE 없음"만 위에서 다룸)
- 프론트엔드 로그인·승인 화면: 서버가 인가를 다 하므로 화면 쪽 숨김은 편의 기능

<!-- 링크 -->
[1]: ../../src/main/java/com/iot/project/common/SecurityConfig.java#L28
[2]: ../../src/test/java/com/iot/project/ChangeRequest/LoginApprovalTest.java#L93
[3]: ../../src/test/java/com/iot/project/ChangeRequest/LoginApprovalTest.java#L71
[4]: ../../src/main/java/com/iot/project/common/CurrentUser.java#L27
[5]: ../../src/main/java/com/iot/project/QualityCase/QualityCaseService.java#L112
[6]: ../../src/test/java/com/iot/project/ChangeRequest/LoginApprovalTest.java#L106
[7]: ../../src/main/java/com/iot/project/ChangeRequest/ChangeRequestService.java#L53
[8]: ../../src/test/java/com/iot/project/ChangeRequest/LoginApprovalTest.java#L140
[9]: ../../src/test/java/com/iot/project/ChangeRequest/LoginApprovalTest.java#L164
[10]: ../../src/main/java/com/iot/project/ChangeRequest/ChangeRequestService.java#L30
[11]: ../../src/main/java/com/iot/project/ChangeRequest/ChangeRequestRepository.java#L14
[12]: ../../src/main/java/com/iot/project/ChangeRequest/ChangeRequestRepository.java#L17
[13]: ../../src/main/java/com/iot/project/ChangeRequest/ChangeRequestService.java#L67
[14]: ../../src/test/java/com/iot/project/ChangeRequest/LoginApprovalTest.java#L196
[15]: ../../src/main/java/com/iot/project/common/MeController.java
[16]: ../../src/main/java/com/iot/project/ChangeRequest/ChangeRequest.java
[17]: ../../src/main/java/com/iot/project/ChangeRequest/ChangeRequestController.java
[18]: ../../src/main/java/com/iot/project/ChangeRequest/ChangeRequestResponse.java
[19]: ../../src/main/java/com/iot/project/ChangeRequest/RejectRequest.java
[20]: ../../src/main/resources/db/migration/V5__login_and_change_request.sql
