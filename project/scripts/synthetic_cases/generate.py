"""가상 품질 사례 생성기 (0~4단계). 결과는 run_eval.py가 읽는 cases.json·eval.json 형식.

  .venv/bin/python generate.py catalog              # 0. 카탈로그 초안 → out/gen/catalog.json (사람이 검토)
  .venv/bin/python generate.py plan [--clusters 300 --noise 100 --queries 100]   # 1. 계획 (시드 고정)
  .venv/bin/python generate.py write [--batch]      # 2~4. 작성 → 검증 → 재생성 1회 → cases.json·eval.json

write는 응답을 out/gen/raw.json에 한 건씩 쌓아 두므로 중단 후 다시 실행하면 이미 받은 요청은 다시 보내지 않는다.
--batch 없이는 일반 API(파일럿용), --batch면 Batch API(50% 할인, 보통 1시간 안).
API 키는 프로젝트 루트 .env의 ANTHROPIC_API_KEY.
"""
import argparse
import json
import os
import random
import sys
import time
from concurrent.futures import ThreadPoolExecutor
from pathlib import Path

import anthropic
from anthropic.types.message_create_params import MessageCreateParamsNonStreaming
from anthropic.types.messages.batch_create_params import Request

HERE = Path(__file__).parent
GEN = HERE / "out" / "gen"
ENV = HERE.parents[1] / ".env"
TOKENIZER = Path.home() / "models/pixie-rune-onnx/tokenizer.json"
WRITER = "claude-sonnet-5-5"
CHECKER = "claude-haiku-5-5"
MAX_DOC_TOKENS = 900  # 백엔드 상한 1024, 문서 형식의 라벨·줄바꿈 몫을 남긴다
SEED = 42


def load_env():
    if "ANTHROPIC_API_KEY" not in os.environ and ENV.exists():
        for line in ENV.read_text().splitlines():
            if line.startswith("ANTHROPIC_API_KEY="):
                os.environ["ANTHROPIC_API_KEY"] = line.split("=", 1)[1].strip().strip('"')


def read(name):
    return json.loads((GEN / name).read_text())


def write_json(name, data):
    GEN.mkdir(parents=True, exist_ok=True)
    (GEN / name).write_text(json.dumps(data, ensure_ascii=False, indent=1))


def schema(props):
    """모든 필드 필수 문자열/배열 JSON 스키마."""
    return {"type": "json_schema", "schema": {
        "type": "object", "properties": props, "required": list(props), "additionalProperties": False}}


STR = {"type": "string"}


def params(model, prompt, fmt, max_tokens=4000):
    return MessageCreateParamsNonStreaming(
        model=model, max_tokens=max_tokens, messages=[{"role": "user", "content": prompt}],
        output_config={"format": fmt, "effort": "low"})


def text_of(msg):
    if msg.stop_reason != "end_turn":
        raise ValueError(f"stop_reason={msg.stop_reason}")
    return next(b.text for b in msg.content if b.type == "text")


def run(client, reqs, use_batch):
    """{custom_id: params} → {custom_id: 응답 텍스트 또는 None(실패)}. raw.json에 누적해 재실행 시 건너뛴다."""
    raw = read("raw.json") if (GEN / "raw.json").exists() else {}
    todo = {k: v for k, v in reqs.items() if k not in raw}
    if todo:
        print(f"요청 {len(todo)}건 ({'Batch' if use_batch else '일반'} API)")
        if use_batch:
            batch = client.messages.batches.create(
                requests=[Request(custom_id=k, params=v) for k, v in todo.items()])
            print(f"batch {batch.id}")
            while (b := client.messages.batches.retrieve(batch.id)).processing_status != "ended":
                print(f"  진행 중 {b.request_counts.processing}건 남음")
                time.sleep(60)
            for r in client.messages.batches.results(batch.id):
                raw[r.custom_id] = text_of(r.result.message) if r.result.type == "succeeded" else None
        else:
            def one(item):
                k, p = item
                try:
                    return k, text_of(client.messages.create(**p))
                except (anthropic.APIError, ValueError) as e:
                    print(f"  실패 {k}: {e}")
                    return k, None
            with ThreadPoolExecutor(4) as pool:
                for k, t in pool.map(one, todo.items()):
                    raw[k] = t
        write_json("raw.json", raw)
    return {k: raw[k] for k in reqs}


# ---------- 0. 카탈로그 ----------

CATALOG_PROMPT = """자동차 부품 제조 품질 담당자용 시스템의 검색 품질 평가에 쓸 가상 카탈로그를 만들어라.
- 서로 다른 제조 공정 8개 (예: 사출 성형, 프레스, 스폿 용접, 도장, 열처리, CNC 가공, 조립, 다이캐스팅 — 겹치지 않게)
- 공정마다: 그 공정을 거치는 부품 2개, 설비 2대, 불량 유형 5개
- 불량 유형마다 서로 구분되는 근본 원인 5개. 원인마다:
  - cause: 확정 원인 한 문장 (구체적인 기계적·재료적·공정적 메커니즘)
  - clues: 원인을 확정하기 전 현장에서 관찰 가능한 단서 4개 (측정값 경향, 발생 위치, 시점, 변경 이력 등).
    같은 불량의 다른 원인과 단서가 겹치지 않게 써라. 원인 이름을 단서에 그대로 쓰지 마라.
  - action: 대표 조치 한 문장
모든 내용은 한국어. 불량 유형 이름은 20자 이내."""

CAUSE = {"type": "object", "additionalProperties": False, "required": ["cause", "clues", "action"],
         "properties": {"cause": STR, "clues": {"type": "array", "items": STR}, "action": STR}}
DEFECT = {"type": "object", "additionalProperties": False, "required": ["defectType", "causes"],
          "properties": {"defectType": STR, "causes": {"type": "array", "items": CAUSE}}}
NAMED = {"type": "array", "items": {"type": "object", "additionalProperties": False,
                                     "required": ["name"], "properties": {"name": STR}}}
PROCESS = {"type": "object", "additionalProperties": False,
           "required": ["name", "products", "equipments", "defects"],
           "properties": {"name": STR, "products": NAMED, "equipments": NAMED,
                          "defects": {"type": "array", "items": DEFECT}}}


def cmd_catalog(client):
    with client.messages.stream(**params(WRITER, CATALOG_PROMPT, schema(
            {"processes": {"type": "array", "items": PROCESS}}), max_tokens=64000)) as s:
        data = json.loads(text_of(s.get_final_message()))
    # 코드는 생성기가 붙인다 (LLM이 만든 코드는 형식이 흔들림)
    for i, p in enumerate(data["processes"], 1):
        p["processCode"] = f"SYN-PR-{i:02}"
        for j, x in enumerate(p["products"], 1):
            x["productCode"] = f"SYN-P-{i:02}{j}"
        for j, x in enumerate(p["equipments"], 1):
            x["equipmentCode"] = f"SYN-EQ-{i:02}{j}"
        for j, d in enumerate(p["defects"], 1):
            d["defectType"] = d["defectType"][:50]
            for k, c in enumerate(d["causes"], 1):
                c["causeId"] = f"K{i:02}{j}{k}"
    write_json("catalog.json", data)
    n = sum(len(d["causes"]) for p in data["processes"] for d in p["defects"])
    print(f"공정 {len(data['processes'])}개, 원인 {n}개 → out/gen/catalog.json 검토 후 plan 실행")


# ---------- 1. 계획 ----------

def cmd_plan(args):
    rnd = random.Random(SEED)
    cat = read("catalog.json")
    defects = [(p, d) for p in cat["processes"] for d in p["defects"] if len(d["causes"]) >= 3]
    slots, n = [], 0

    def slot(p, d, cause, role, cluster, negated=None):
        nonlocal n
        n += 1
        prod = rnd.choice(p["products"])
        qty = rnd.randrange(300, 5000, 50)
        return {"genId": f"G{n:04}", "clusterId": cluster, "role": role, "causeId": cause["causeId"],
                "negatedCauseId": negated["causeId"] if negated else None,
                "productCode": prod["productCode"], "processCode": p["processCode"],
                "equipmentCode": rnd.choice(p["equipments"])["equipmentCode"],
                "lotNo": f"SYN-L-{n:05}", "defectType": d["defectType"],
                "productionQuantity": qty, "defectQuantity": rnd.randint(1, qty // 10),
                "occurredAt": f"2026-{rnd.randint(1, 10):02}-{rnd.randint(1, 28):02}T{rnd.randint(7, 22):02}:{rnd.choice(['00', '30'])}:00",
                "clues": rnd.sample(next(c for c in d["causes"] if c is cause)["clues"], 2)}

    for i in range(args.clusters):
        p, d = defects[i % len(defects)]  # 불량마다 고르게
        a, s, c = rnd.sample(d["causes"], 3)
        cid = f"C{i + 1:03}"
        slots += [slot(p, d, a, "ANCHOR", cid), slot(p, d, s, "SIMILAR", cid), slot(p, d, c, "CONFUSING", cid, negated=a)]
    for _ in range(args.noise):
        p, d = rnd.choice(defects)
        slots.append(slot(p, d, rnd.choice(d["causes"]), "NOISE", None))

    anchors = rnd.sample([s for s in slots if s["role"] == "ANCHOR"], args.queries)
    queries = []
    for i, a in enumerate(anchors, 1):
        p = next(x for x in cat["processes"] if x["processCode"] == a["processCode"])
        d = next(x for x in p["defects"] if x["defectType"] == a["defectType"])
        cause = next(c for c in d["causes"] if c["causeId"] == a["causeId"])
        qty = rnd.randrange(300, 5000, 50)
        queries.append({"queryId": f"Q{i:03}", "clusterId": a["clusterId"], "causeId": a["causeId"],
                        "productCode": a["productCode"], "processCode": a["processCode"],
                        "equipmentCode": a["equipmentCode"], "lotNo": f"SYN-L-9{i:04}",
                        "defectType": a["defectType"], "productionQuantity": qty,
                        "defectQuantity": rnd.randint(1, qty // 10), "occurredAt": "2026-11-01T09:00:00",
                        "clues": rnd.sample(cause["clues"], 2)})  # 사례와 다른 단서 조합일 수 있다
    write_json("plan.json", {"slots": slots, "queries": queries})
    print(f"사례 {len(slots)}건, 질의 {len(queries)}건 → out/gen/plan.json")


# ---------- 2~4. 작성·검증 ----------

CASE_FMT = schema({"title": STR, "problemDescription": STR, "rootCause": STR,
                   "correctiveAction": STR, "resultSummary": STR})
QUERY_FMT = schema({"title": STR, "problemDescription": STR})
CHECK_FMT = schema({"answer": STR})


def case_prompt(s, ctx, attempt):
    p, d, cause, neg = ctx
    lines = [
        "자동차 부품 공장의 해결 완료된 품질 사례 한 건을 담당자가 쓴 것처럼 작성하라. 한국어, 사내 보고서 문체.",
        f"공정: {p['name']} / 불량 유형: {d['defectType']}",
        f"관찰된 단서(문제 설명에 녹여 쓰기): {'; '.join(s['clues'])}",
        f"확정 원인: {cause['cause']}",
        f"참고 조치: {cause['action']}",
        "- title: 40자 이내, 원인을 드러내지 않는 증상 중심 제목",
        "- problemDescription: 2~4문장. 증상·발생 상황·관찰 내용. 원인은 쓰지 말 것",
        "- rootCause: 1~2문장 / correctiveAction: 1~2문장 / resultSummary: 1문장",
    ]
    if neg:
        lines.append(f"- 조사 과정에서 '{neg['cause']}' 가능성을 먼저 의심했으나 확인 결과 원인이 아니었다는 내용을 "
                     "problemDescription 또는 rootCause에 한 문장으로 넣어라 (표현은 자유롭게 바꿔 써라).")
    if attempt:
        lines.append("- 이전 작성본이 확정 원인과 맞지 않게 읽혔다. 확정 원인이 분명히 드러나게 써라.")
    return "\n".join(lines)


def query_prompt(q, ctx):
    p, d = ctx
    return "\n".join([
        "자동차 부품 공장에서 방금 등록된, 아직 원인을 모르는 품질 문제 한 건을 담당자가 쓴 것처럼 작성하라. 한국어.",
        f"공정: {p['name']} / 불량 유형: {d['defectType']}",
        f"관찰된 단서: {'; '.join(q['clues'])}",
        "- title: 40자 이내 증상 중심 / problemDescription: 2~3문장, 증상과 관찰만. 원인 추측은 쓰지 말 것",
        "- 단서 문장을 그대로 옮기지 말고 현장 담당자 표현으로 바꿔 써라 (수치는 유지 가능)",
    ])


def check_prompt(case, causes):
    opts = "\n".join(f"{c['causeId']}: {c['cause']}" for c in causes)
    return (f"다음 품질 사례에서 최종 확정된 근본 원인에 해당하는 보기의 ID 하나만 answer에 넣어라. "
            f"'원인이 아니었다'고 배제된 것은 답이 아니다.\n\n제목: {case['title']}\n문제: {case['problemDescription']}\n"
            f"원인: {case['rootCause']}\n조치: {case['correctiveAction']}\n\n보기:\n{opts}")


def cmd_write(client, use_batch):
    from tokenizers import Tokenizer
    tok = Tokenizer.from_file(str(TOKENIZER))
    cat, plan = read("catalog.json"), read("plan.json")
    proc = {p["processCode"]: p for p in cat["processes"]}
    defect = {(p["processCode"], d["defectType"]): d for p in cat["processes"] for d in p["defects"]}
    cause = {c["causeId"]: c for d in defect.values() for c in d["causes"]}

    def ctx(s):
        d = defect[(s["processCode"], s["defectType"])]
        return proc[s["processCode"]], d, cause[s["causeId"]], cause.get(s.get("negatedCauseId"))

    def deterministic(s, out):
        if any(not v.strip() for v in out.values()):
            return "빈 필드"
        if len(out["title"]) > 200:
            return "제목 200자 초과"
        doc = "\n".join([s["defectType"], *out.values()])
        if len(tok.encode(doc).ids) > MAX_DOC_TOKENS:
            return "토큰 초과"
        return None

    # 질의는 사례 문장을 보지 않으므로 사례와 같은 회차에 함께 보낸다
    qreqs = {f"q_{q['queryId']}": params(WRITER, query_prompt(q, ctx(q)[:2]), QUERY_FMT) for q in plan["queries"]}
    done, rejected, pending = {}, {}, plan["slots"]
    for attempt in range(2):  # 최초 + 재생성 1회
        reqs = {f"w{attempt}_{s['genId']}": params(WRITER, case_prompt(s, ctx(s), attempt), CASE_FMT) for s in pending}
        res = run(client, reqs | (qreqs if attempt == 0 else {}), use_batch)
        if attempt == 0:
            qres = {k: res[k] for k in qreqs}
        written = {}
        for s in pending:
            t = res[f"w{attempt}_{s['genId']}"]
            out = json.loads(t) if t else None
            err = "응답 실패" if out is None else deterministic(s, out)
            if err:
                rejected[s["genId"]] = err
            else:
                written[s["genId"]] = out
        by_id = {s["genId"]: s for s in pending}
        checks = run(client, {f"v{attempt}_{g}": params(CHECKER, check_prompt(o, ctx(by_id[g])[1]["causes"]), CHECK_FMT, 2000)
                              for g, o in written.items()}, use_batch)
        retry = []
        for g, o in written.items():
            t = checks[f"v{attempt}_{g}"]
            ans = json.loads(t)["answer"].strip() if t else None
            if ans == by_id[g]["causeId"]:
                done[g] = o
                rejected.pop(g, None)
            else:
                rejected[g] = f"역추출 불일치 ({ans})"
                retry.append(by_id[g])
        pending = retry + [by_id[g] for g in rejected if g in by_id and g not in written]
        print(f"{attempt + 1}회차: 통과 {len(done)}, 실패 {len(pending)}")
        if not pending:
            break

    gen_fields = ["genId", "clusterId", "role", "productCode", "processCode", "equipmentCode", "lotNo",
                  "defectType", "productionQuantity", "defectQuantity", "occurredAt"]
    cases = [{k: s[k] for k in gen_fields} | {"causeId": s["causeId"], "negatedCauseId": s["negatedCauseId"]} | done[s["genId"]]
             for s in plan["slots"] if s["genId"] in done]
    queries = []
    for q in plan["queries"]:
        t = qres[f"q_{q['queryId']}"]
        if not t:
            continue
        # 정답 = 같은 원인으로 확정된 모든 사례(클러스터 무관), 혼동 = 그 원인을 부정한 사례
        relevant = [c["genId"] for c in cases if c["causeId"] == q["causeId"]]
        confusing = [c["genId"] for c in cases if c["negatedCauseId"] == q["causeId"] and c["causeId"] != q["causeId"]]
        if not relevant:
            continue
        keep = ["queryId", "clusterId", "productCode", "processCode", "equipmentCode", "lotNo", "defectType",
                "productionQuantity", "defectQuantity", "occurredAt"]
        queries.append({k: q[k] for k in keep} | {"relevant": relevant, "confusing": confusing} | json.loads(t))

    used = {c["productCode"] for c in cases} | {q["productCode"] for q in queries}
    master = {
        "products": [{"productCode": x["productCode"], "name": x["name"], "modelName": x["productCode"]}
                     for p in cat["processes"] for x in p["products"] if x["productCode"] in used],
        "processes": [{"processCode": p["processCode"], "name": p["name"]} for p in cat["processes"]],
        "equipments": [{"equipmentCode": x["equipmentCode"], "name": x["name"], "processCode": p["processCode"]}
                       for p in cat["processes"] for x in p["equipments"]],
    }
    write_json("cases.json", {"_note": "generate.py 생성. 정답=같은 causeId 사례 전체, 혼동=그 원인을 부정한 사례"} | master | {"cases": cases})
    write_json("eval.json", {"queries": queries})
    write_json("rejected.json", rejected)
    print(f"사례 {len(cases)}건, 질의 {len(queries)}건, 폐기 {len(rejected)}건 → out/gen/ (eval.json은 사람이 검토)")


def main():
    ap = argparse.ArgumentParser()
    ap.add_argument("cmd", choices=["catalog", "plan", "write"])
    ap.add_argument("--batch", action="store_true")
    ap.add_argument("--clusters", type=int, default=300)
    ap.add_argument("--noise", type=int, default=100)
    ap.add_argument("--queries", type=int, default=100)
    args = ap.parse_args()
    load_env()
    if args.cmd == "plan":
        return cmd_plan(args)
    client = anthropic.Anthropic()
    {"catalog": lambda: cmd_catalog(client), "write": lambda: cmd_write(client, args.batch)}[args.cmd]()


if __name__ == "__main__":
    sys.exit(main())
