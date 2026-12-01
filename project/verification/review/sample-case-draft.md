# 코드 검토 체크리스트 (시연용 테스트 사례 자동 작성)

- 목적: 모든 코드를 읽지 않고, 설계 의도·데이터 흐름에 필요한 핵심 코드만 직접 확인
- 범위: main(3676ad0)의 `SampleCaseService`, 작성 2026-12-01 (구현은 PR #18)
- 코드 링크를 누르면 해당 파일·행으로 이동 (행 번호는 작성 시점 기준)
- 근거: `CLAUDE.md` "시연용 테스트 사례 자동 작성" 항목 (설계 문서 없음)
- 우선순위: **필수**(설계 결정 보장 여부) / **중요**(경계 상황 정합성) / **낮음**(영향이 좁은 부가 로직)
- 추천 순서: 1-1 → 5-1
  - 시연 보조 기능이라 항목이 적다. 데이터에 남는 것이 없는지(1-1)만 확실히 보면 된다

## 1. 비즈니스 규칙과 조건 분기

### 1-1 · 중요

- [ ] [`SampleCaseService.java:65`][1] `draft`

**역할** — 무작위 해결 사례 하나를 소재로 Claude가 원인 없는 새 문제를 쓰게 하고, **저장하지 않고** 등록 화면 입력값만 돌려준다

**확인**

1. 저장 코드가 없다 → 사용자가 등록 버튼을 눌러야 일반 `POST /api/quality-cases`로 들어간다. 원인 없는 OPEN이라 인덱싱·검색 노출과 무관
2. 수량·LOT·날짜·제품·공정·설비는 코드가 정하고(74~81행), Claude는 불량 유형·제목·설명 3개만(52~56행). 설비를 소재 사례에서 그대로 가져오므로 "설비는 공정 소속" 규칙이 자동으로 맞는다
3. 불량 수량 `nextInt(1, production / 10)` ≤ 생산 수량 → 등록 때 수량 검증(400)에 걸리지 않음
4. 64행 트랜잭션 없음: Claude 호출(약 9초) 동안 커넥션을 쥐지 않는다. `findWithRefsById`가 제품·공정·설비를 join fetch해 트랜잭션 밖에서도 지연 로딩이 필요 없다
5. 소재 사례의 관찰 문장을 그대로 넘기므로, "문장은 새로 써라"는 프롬프트로만 지킨다(31행). 거의 같은 문장이 나오면 시연에서 유사도가 비정상적으로 높게 보일 수 있다

**잘못되면** — 시연 중 원인이 들어간 사례가 등록됨(분석 결과가 정답을 베낀 것처럼 보임)

**근거** — [`LoginApprovalTest.API_키가_없으면_테스트_사례_작성만_503`][2] (Claude 호출 자체는 테스트 없음, **수동 확인 필요** — 화면 확인 2번 항목에서 확인함)

## 5. 외부 연동과 실패 처리

### 5-1 · 낮음

- [ ] [`SampleCaseService.java:84`][3] `write` + `:111` `client`

**역할** — Anthropic Java SDK 구조화 출력(`Written` record), 거절 시 서버 측 자동 대체 모델

**확인**

1. 키 없음은 66행에서 바로 503, 클라이언트는 첫 호출 때 생성(110행) → 키가 없어도 앱 기동과 다른 기능은 정상
2. 104행은 `AnthropicException`과 `IllegalStateException`만 503으로 바꾼다. 구조화 출력이 필드를 null로 주면 80·81행 `truncate`에서 NPE → 503이 아니라 500
3. `problemDescription`은 길이를 자르지 않는다 → 등록 시 컬럼 길이나 토큰 상한(분석 요청 때 1024)에 걸릴 수 있지만, 저장 전 화면에서 사용자가 보고 등록하므로 영향이 좁다

**잘못되면** — 드물게 버튼이 503 대신 500을 받음(화면 동작은 같음: 실패 표시)

**열린 질문** — 2번 null → 500을 503으로 맞출지 (출시용 아님 기준이면 그대로 둬도 됨)

---

## 제외한 코드

- `QualityCaseController.sampleDraft`(19행): 위임만
- `Draft`·`Written` record
- `QualityCaseRepository.findRandomResolvedId`(17행): `ORDER BY RAND()`, 데이터 1,000건 규모라 그대로 (ponytail 주석 있음)
- 비용: 건당 약 $0.01, MEMBER도 호출 가능 → 터널 주소를 아는 사람이 누를 수 있음은 사용자가 감수하기로 함(CLAUDE.md 시연 배포 항목)

<!-- 링크 -->
[1]: ../../src/main/java/com/iot/project/QualityCase/SampleCaseService.java#L65
[2]: ../../src/test/java/com/iot/project/ChangeRequest/LoginApprovalTest.java#L191
[3]: ../../src/main/java/com/iot/project/QualityCase/SampleCaseService.java#L84
