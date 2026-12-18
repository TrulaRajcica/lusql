"""Hookovi Claude Codea: policy prije svakog alata i trace poslije — pravila u kodu, ne u promptu.

Poziva ih .claude/settings.json kroz omotač harness/bin/hook <Događaj> (JSON događaja na stdinu), koji
pokreće python -m harness.hooks <Događaj> i svaku grešku pokretanja pretvara u izlazni kod 2 (G5).

PreToolUse   — policy. Sub-agent (u ulazu ima agent_id): čita samo engine/, docs/, CLAUDE.md, PLAN.md;
               piše samo pod engine/; postojeći test koji nije u datotekama aktivnog koraka → pita
               čovjeka; nema ljuske ni mreže; od MCP alata smije samo gate i čitanje stanja.
               Glavna sesija (orkestrator): ne piše engine/ (to rade sub-agenti), ne uređuje LOG.md,
               PLAN.md, state/ ni runs/ (samo MCP alati i hookovi) — ni alatom, ni ljuskom, ni kodom
               interpretera (python -c, heredoc, skripta iz datoteke); nema mreže iz ljuske ni iz koda.
               Nitko ne čita .env. Ljuska glavne sesije i dalje nije pješčanik: ovo su heuristike nad
               tekstom naredbe (model prijetnji, G1).
PostToolUse  — svaki poziv alata u runs/<session_id>.jsonl (alat, tko, korak, trajanje, ishod).
SubagentStart/SubagentStop — početak i kraj sub-agenta; na kraju tokeni i cijena iz njegovog transkripta,
               uz korak i pokušaj iz state/ (iz toga step_finish računa trošak koraka).
SessionStart/Stop — granice sesije.

Hook nikad ne smije srušiti rad zbog vlastite greške u traceu, ali policy greška = odbijanje.
"""

from __future__ import annotations

import json
import os
import re
import sys
from pathlib import Path
from typing import Any

from . import models
from .policy import Action, Decision, SECRET_NAMES, _is_test_path, _normalize, classify
from .state import StateStore
from .trace import Tracer, agent_span_id

MCP_PREFIX = "mcp__lusql-harness__"
SUBAGENT_MCP = {"run_gradle", "harness_status", "plan_step", "log_tail", "plan_validate"}
HUMAN_MCP = {"plan_save", "step_retry", "phase_complete"}   # uvijek potvrda čovjeka
READ_TOOLS = {"Read", "Glob", "Grep", "LS", "NotebookRead"}
WRITE_TOOLS = {"Write", "Edit", "MultiEdit", "NotebookEdit"}
NETWORK_TOOLS = {"WebFetch", "WebSearch"}
PROTECTED = re.compile(r"(^|[\s/'\"=(])(engine/|LOG\.md|PLAN\.md|state/|runs/)")
WRITE_CMD = re.compile(r"(^|\s)(tee|mv|cp|rm|truncate|dd|install|touch|ln)(\s|$)|\bsed\s+(-[a-zA-Z]*i|--in-place)|\bperl\s+-[a-zA-Z]*i")
REDIRECT = re.compile(r"(?<![0-9&<])>{1,2}(?!&)\s*([^\s;|&]+)")
# Mreža iz ljuske: alati koji otvaraju vezu prema van (git push je zabranjen u postavkama).
NET_CMD = re.compile(r"(^|[\s;&|(`])(curl|wget|nc|ncat|netcat|ssh|scp|sftp|rsync|telnet|ftp)(\s|$)")
# Kod interpretera: pisanje u datoteke i mreža (heuristika — vidi G1 u modelu prijetnji).
CODE_WRITE = re.compile(r"open\([^)]*,\s*(?:mode\s*=\s*)?['\"][rbt]*[wax+][rwxabt+]*['\"]|write_text|write_bytes|\.write\(|unlink|"
                        r"os\.(remove|replace|rename|truncate)|\.rename\(|shutil\.|writeFileSync|appendFile|"
                        r"\bfs\.(write|append|rm|unlink)")
CODE_NET = re.compile(r"\burllib\b|\brequests\.|http\.client|\bsocket\.|\bhttpx\b|\bfetch\(|XMLHttpRequest|"
                      r"\bLWP::|Net::HTTP")
INTERP = re.compile(r"(^|[\s;&|(])(python3?(\.\d+)?|node|perl|ruby|bash|sh|zsh)(\s|$)")
SCRIPT_ARG = re.compile(r"(?:^|[\s;&|(])(?:python3?(?:\.\d+)?|node|perl|ruby|bash|sh|zsh)\s+(?:-[A-Za-z]+\s+)*"
                        r"([^\s;&|<>-][^\s;&|<>]*\.(?:py|js|mjs|pl|rb|sh))")
# interni alati Claude Codea bez pristupa datotekama (predaja rezultata, popis zadataka, učitavanje shema)
HARMLESS = {"SubagentHandback", "TodoWrite", "ToolSearch"}


def _root(event: dict) -> Path:
    return Path(os.environ.get("CLAUDE_PROJECT_DIR") or event.get("cwd") or ".").resolve()


def _rel(root: Path, raw: str | None) -> str | None:
    """Put relativno na korijen projekta; None ako izlazi iz projekta."""
    if not raw:
        return None
    p = Path(raw)
    if p.is_absolute():
        try:
            return p.resolve().relative_to(root).as_posix() or "."
        except ValueError:
            return None
    n = _normalize(raw)
    return None if n is None else n.as_posix()


def _path_of(tool: str, inp: dict) -> str | None:
    return inp.get("file_path") or inp.get("notebook_path") or inp.get("path")


def _is_secret(rel: str) -> bool:
    name = rel.rsplit("/", 1)[-1]
    return name in SECRET_NAMES or (name.startswith(".env") and name != ".env.example")


def _step_files(root: Path) -> set[str]:
    """Datoteke aktivnog koraka iz plana — njegovi vlastiti testovi smiju se mijenjati između pokušaja."""
    try:
        cur = StateStore(root / "state").load().current_step
        if not cur:
            return set()
        plan = json.loads((root / "state" / "plan.json").read_text(encoding="utf-8"))
        return next((set(s["files"]) for s in plan["steps"] if s["id"] == cur), set())
    except (OSError, ValueError, KeyError):
        return set()


def decide(event: dict) -> tuple[str | None, str]:
    """Vrati (allow|deny|ask|None, razlog). None = bez odluke (vrijede obične dozvole Claude Codea)."""
    root = _root(event)
    tool = event.get("tool_name", "")
    inp = event.get("tool_input") or {}
    sub = bool(event.get("agent_id"))
    who = f"sub-agent '{event.get('agent_type') or '?'}'" if sub else "orkestrator"

    # Tajne: nitko, ni kroz alat za čitanje ni kroz ljusku.
    raw = _path_of(tool, inp)
    rel = _rel(root, raw) if raw else None
    if rel and _is_secret(rel):
        return "deny", f"pristup tajnama ({rel}) nije dopušten nikome"
    if tool == "Bash" and re.search(r"(^|[\s/\"'])\.env(?!\.example)\b", inp.get("command", "")):
        return "deny", "pristup .env datoteci nije dopušten nikome"

    if tool in NETWORK_TOOLS:
        return "deny", "mreža nije dopuštena nikome (WebFetch/WebSearch)"

    if tool.startswith("mcp__"):
        name = tool[len(MCP_PREFIX):] if tool.startswith(MCP_PREFIX) else None
        if sub and name not in SUBAGENT_MCP:
            return "deny", (f"{who} smije od MCP alata samo {sorted(SUBAGENT_MCP)}; stanje koraka i LOG vodi "
                            "orkestrator. Ako je sučelje nejasno, završi s porukom BLOCKED i razlogom.")
        if name in HUMAN_MCP:
            return "ask", f"{name} traži ljudsko odobrenje (promjena plana, odblokiranje ili zatvaranje faze)"
        return ("allow", "MCP alat harnessa") if name else (None, "")

    if not sub:
        return _decide_main(root, tool, inp, rel, raw)

    # --- sub-agent ---
    if tool == "Bash":
        return "deny", "sub-agenti nemaju ljusku; gate pokreni alatom mcp__lusql-harness__run_gradle"
    if tool in NETWORK_TOOLS:
        return "deny", "sub-agenti nemaju pristup mreži"
    if tool in HARMLESS:
        return "allow", "interni alat bez pristupa datotekama"
    if tool in ("Glob", "Grep") and (not raw or rel == "."):
        first = str(inp.get("pattern") or "").lstrip("./").split("/", 1)[0]
        if tool == "Glob" and first in ("engine", "docs"):     # Glob "engine/**/*.java" bez path
            return "allow", "uzorak je unutar dopuštene mape"
        return "deny", ("navedi parametar path: engine/ ili docs/ (ili Glob uzorak koji počinje s engine/) — "
                        "pretraga cijelog projekta nije dopuštena")
    if tool in READ_TOOLS:
        dec, why = classify(Action("read_file", rel if rel else "/izvan"))
        return ("allow", why) if dec is Decision.AUTO else ("deny", why)
    if tool in WRITE_TOOLS:
        if rel is None:
            return "deny", f"put izlazi iz projekta: {raw}"
        dec, why = classify(Action("write_file", rel), existing=lambda p: (root / p).exists())
        if dec is Decision.APPROVE and rel in _step_files(root):
            return "allow", "test pripada aktivnom koraku"
        return {Decision.AUTO: "allow", Decision.APPROVE: "ask", Decision.DENY: "deny"}.get(dec, "ask"), why
    if tool in ("Agent", "Task"):
        return "deny", "sub-agent ne pokreće druge agente"
    return "ask", f"nepoznat alat za sub-agenta: {tool}"


def _decide_main(root: Path, tool: str, inp: dict, rel: str | None, raw: str | None) -> tuple[str | None, str]:
    if tool in WRITE_TOOLS and rel is not None:
        top = rel.split("/", 1)[0]
        if top == "engine":
            return "deny", "engine/ pišu samo sub-agenti harnessa (CLAUDE.md) — delegiraj korak"
        if rel in ("LOG.md", "PLAN.md") or top == "state":
            return "deny", f"{rel} se mijenja samo MCP alatima harnessa (step_*, plan_save, log_note)"
        if top == "runs":
            return "deny", f"{rel}: trace pišu samo hookovi (hash lanac)"
    if tool == "Bash":
        cmd = inp.get("command", "")
        if bash_writes_protected(cmd):
            return "deny", ("ljuska ne smije mijenjati engine/, LOG.md, PLAN.md, state/ ni runs/ — "
                            "koristi sub-agente i MCP alate")
        if NET_CMD.search(_strip_quoted(cmd)):
            return "deny", "mreža iz ljuske nije dopuštena (curl, wget, ssh, …)"
        verdict = code_verdict(root, cmd)
        if verdict:
            return "deny", verdict
    return None, ""


def _code_bodies(root: Path, cmd: str) -> list[tuple[str, str]]:
    """Kod koji naredba predaje interpreteru: -c/-e argumenti, heredoc tijela i skripte iz datoteke."""
    bodies: list[tuple[str, str]] = []
    if INTERP.search(cmd):
        for m in re.finditer(r"\s-[ce]\s+(?:'([^']*)'|\"((?:\\.|[^\"\\])*)\")", cmd, flags=re.S):
            bodies.append(("-c/-e", m.group(1) if m.group(1) is not None else m.group(2)))
        for m in re.finditer(r"<<-?\s*['\"]?(\w+)['\"]?[^\n]*\n(.*?)\n\1\b", cmd, flags=re.S):
            bodies.append(("heredoc", m.group(2)))
    for m in SCRIPT_ARG.finditer(cmd):
        p = Path(m.group(1)).expanduser()
        p = p if p.is_absolute() else root / p
        try:
            if p.is_file() and p.stat().st_size < 1_000_000:
                bodies.append((m.group(1), p.read_text(encoding="utf-8", errors="replace")))
        except OSError:
            pass
    return bodies


def code_verdict(root: Path, cmd: str) -> str | None:
    """Razlog odbijanja ako kod interpretera piše u zaštićene putove ili otvara mrežu; inače None."""
    for where, body in _code_bodies(root, cmd):
        if CODE_NET.search(body):
            return f"kod interpretera ({where}) otvara mrežu — nije dopušteno"
        if PROTECTED.search(body) and CODE_WRITE.search(body):
            return (f"kod interpretera ({where}) spominje engine/, LOG.md, PLAN.md, state/ ili runs/ i piše "
                    "datoteke — te putove mijenjaju samo sub-agenti, MCP alati i hookovi")
    return None


def _strip_quoted(cmd: str) -> str:
    """Makni tijela heredoca i sadržaj navodnika (kod i tekst nisu ciljevi pisanja)."""
    cmd = re.sub(r"<<-?\s*['\"]?(\w+)['\"]?.*?\n\1\b", " ", cmd, flags=re.S)
    return re.sub(r"'[^']*'|\"(?:\\.|[^\"\\])*\"", " Q ", cmd)


def bash_writes_protected(cmd: str) -> bool:
    """Heuristika: piše li naredba u zaštićene putove (preusmjerenje u njih ili naredba za pisanje uz njih)."""
    plain = _strip_quoted(cmd)
    for target in REDIRECT.findall(plain):
        if PROTECTED.search(" " + target):
            return True
    for part in re.split(r"&&|\|\||;|\|", plain):
        if WRITE_CMD.search(part) and PROTECTED.search(part):
            return True
    return False


def pre_tool_use(event: dict) -> dict:
    try:
        decision, reason = decide(event)
    except Exception as e:                                # greška u policyju = odbij (sigurno po zadanom)
        decision, reason = "deny", f"policy greška: {type(e).__name__}: {e}"
    _trace(event, "policy", tool=event.get("tool_name"), decision=decision or "default", reason=reason[:300])
    if decision is None:
        return {}
    return {"hookSpecificOutput": {"hookEventName": "PreToolUse", "permissionDecision": decision,
                                   "permissionDecisionReason": reason}}


# --- trace -------------------------------------------------------------

def _current(root: Path) -> tuple[str | None, int | None]:
    try:
        s = StateStore(root / "state").load()
        st = s.steps.get(s.current_step) if s.current_step else None
        return s.current_step, (st.attempts if st else None)
    except (OSError, ValueError):
        return None, None


def _trace(event: dict, kind: str, **data: Any) -> None:
    try:
        root = _root(event)
        step_id, attempt = _current(root)
        run_id = event.get("session_id") or "bez-sesije"
        agent_id = event.get("agent_id")
        ids: dict[str, str] = {}
        if agent_id:                                      # stablo: run → sub-agent → njegovi događaji
            span = agent_span_id(run_id, str(agent_id))
            ids = {"span_id": span} if kind == "subagent.start" else {"parent_id": span}
        Tracer(root / "runs", run_id=run_id).event(
            kind, agent_id=agent_id, agent_type=event.get("agent_type"),
            step_id=step_id, attempt=attempt, **ids, **data)
    except Exception:                                     # trace nikad ne ruši rad
        pass


def _summary(inp: dict) -> dict:
    out = {}
    for k, v in (inp or {}).items():
        if k in ("content", "new_string", "old_string", "edits"):
            out[k + "_chars"] = len(json.dumps(v)) if not isinstance(v, str) else len(v)
        else:
            out[k] = v if not isinstance(v, str) else v[:300]
    return out


def _ok(resp: Any) -> bool:
    if isinstance(resp, dict):
        if resp.get("is_error") or resp.get("error"):
            return False
        sc = resp.get("structuredContent") or resp.get("structured_content")
        if isinstance(sc, dict) and sc.get("ok") is False:
            return False
    return True


def transcript_usage(path: str | None) -> dict:
    """Tokeni i cijena iz transkripta sub-agenta (JSONL); poruke s istim id-om broje se jednom."""
    usage = {"input_tokens": 0, "output_tokens": 0, "cache_read_tokens": 0, "cache_write_tokens": 0}
    seen, model, turns = set(), None, 0
    if path and Path(path).exists():
        for line in Path(path).read_text(encoding="utf-8").splitlines():
            try:
                rec = json.loads(line)
            except ValueError:
                continue
            msg = rec.get("message") if isinstance(rec, dict) else None
            if not isinstance(msg, dict) or msg.get("role") != "assistant" or not msg.get("usage"):
                continue
            mid = msg.get("id") or id(msg)
            if mid in seen:
                continue
            seen.add(mid)
            turns += 1
            model = msg.get("model") or model
            u = msg["usage"]
            usage["input_tokens"] += int(u.get("input_tokens") or 0)
            usage["output_tokens"] += int(u.get("output_tokens") or 0)
            usage["cache_read_tokens"] += int(u.get("cache_read_input_tokens") or 0)
            usage["cache_write_tokens"] += int(u.get("cache_creation_input_tokens") or 0)
    cost, est = 0.0, True
    if model:
        known = models.is_known(model)
        price_model = model if known else "claude-sonnet-5-5"
        cost = models.cost_usd(price_model, usage["input_tokens"], usage["output_tokens"],
                               usage["cache_read_tokens"], usage["cache_write_tokens"])
        est = not known
    return {**usage, "model": model, "turns": turns, "cost_usd": round(cost, 6), "cost_estimated": est,
            "cost_notional": True}


def handle(name: str, event: dict) -> dict:
    if name == "PreToolUse":
        return pre_tool_use(event)
    if name == "PostToolUse":
        resp = event.get("tool_response")
        _trace(event, "tool", tool=event.get("tool_name"), input=_summary(event.get("tool_input")),
               ok=_ok(resp), duration_ms=event.get("duration_ms"),
               result=(json.dumps(resp, ensure_ascii=False, default=str)[:600] if event.get("tool_name", "").startswith("mcp__") else None))
    elif name == "SubagentStart":
        _trace(event, "subagent.start")
    elif name == "SubagentStop":
        usage = transcript_usage(event.get("agent_transcript_path"))
        if not event.get("agent_type") and not usage["turns"]:
            return {}                                     # prazni interni zaustavi — samo šum u traceu
        _trace(event, "subagent.stop", run_id=event.get("session_id"),
               last_message=(event.get("last_assistant_message") or "")[:500], **usage)
    elif name in ("SessionStart", "Stop", "SessionEnd"):
        _trace(event, f"session.{name.lower()}", source=event.get("source"))
    return {}


def main() -> None:
    name = sys.argv[1] if len(sys.argv) > 1 else ""
    try:
        event = json.loads(sys.stdin.read() or "{}")
    except ValueError:
        event = {}
    out = handle(name, event)
    if out:
        print(json.dumps(out, ensure_ascii=False))


if __name__ == "__main__":
    main()
