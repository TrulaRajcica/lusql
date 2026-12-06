# 002 — Drugi backend: Claude Code headless (`claude -p`)

- **Datum:** 2026-12-06
- **Status:** prihvaćeno uz uvjet (čeka potvrdu profesora da je dopušteno)
- **Dopunjuje:** 001 (kontroler ostaje isti, dodaje se drugi način poziva modela)

## Kontekst

Odluka 001 predviđa poziv modela preko Anthropic API-ja (`AnthropicBackend`). Školski račun
(algebra.hr) ne može otvoriti organizaciju u Claude Consoleu, pa trenutno nema API ključa.
Korisnik ima pretplatu na Claude Code. Bez backenda harness se ne može stvarno pokrenuti, a
pokretljiv harness s tragom "u stvarnom vremenu" je uvjet za bodove iz Part B (inače cap ≤ 29).

## Odluka

Harness dobiva drugi backend, `claude-code`, koji poziva Claude Code CLI u headless načinu
(`claude -p`). Izbor je zastavicom `--backend {claude-code,api}` (zadano `claude-code`, ili
varijabla `HARNESS_BACKEND`). Sve ostalo je isto za oba backenda: kontroler, budžeti, gate
(green gate i dalje ide preko našeg MCP servera), stanje, LOG.md, plan i ljudska odobrenja.

| Dio | `api` | `claude-code` |
|---|---|---|
| Petlja model → alat | naša (`LlmStepAgent`) | Claude Code vrti petlju (`ClaudeCodeStepAgent`) |
| Alati sub-agenta | `Toolbox` izravno | isti `Toolbox` preko MCP servera `lusql-agent` (`harness/agent_mcp.py`) |
| Zatvaranje koraka | `finish`/`report_blocked` iz tool_use bloka | isti alati; orkestrator čita signalnu datoteku MCP servera, ne tekst modela |
| Planer | strukturirani izlaz (`output_config.format`) | `--json-schema` |
| Cijena u traceu | stvarna | `total_cost_usd` iz CLI-ja, označena `cost_notional: true` |
| Vjerodajnice | `ANTHROPIC_API_KEY` / `ant auth login` | prijava u Claude Code (`/login`); ključ se namjerno miče iz okoline |

## Sigurnost i izolacija

Sub-agent ne smije dobiti više ovlasti nego na API backendu. Zato se `claude -p` pokreće ovako:

- `--tools ""`: nema ugrađenih alata (Bash, Edit, Read, WebFetch...). Agent ima samo naših šest
  alata (`--allowedTools` popis + `--strict-mcp-config`), a oni prolaze isti policy: pisanje samo
  pod `engine/`, čitanje samo `engine/`, `docs/`, `CLAUDE.md`, `PLAN.md`, `.env` nikad.
- Ljudsko odobrenje: MCP server govori protokolom preko stdina pa ne može pitati čovjeka. Akcija
  koja traži odobrenje (npr. prepisivanje postojećeg testa) zato se **odbija** (sigurno po zadanom)
  i vidi se u traceu. Odobrenja na razini orkestratora (plan, retry, zatvaranje faze) i dalje
  idu čovjeku u terminalu.
- `--restricted` (ne čita korisnikove postavke ni hookove), privremeni radni direktorij (nema
  CLAUDE.md ni auto-memorije korisnika), `--system-prompt` (naš prompt umjesto zadanog),
  `--disable-slash-commands`, `--no-session-persistence`.
- `--max-budget-usd` po pokušaju i timeout iz `max_minutes` koraka; budžet kontrolera i dalje vrijedi.

## Trace

MCP proces agenta piše u isti `runs/<run_id>.jsonl`, s `parent_id` = span pokušaja
(`LUSQL_PARENT_SPAN`), pa stablo run → faza → korak → pokušaj → alat ostaje cjelovito. Poziv
modela je jedan `llm_call` događaj po pokušaju (`backend: claude-code`, tokeni, `num_turns`,
cijena, `session_id`). Za razliku od API backenda ne vidimo pojedinačne poteze modela, nego
samo njihov zbroj i sve pozive alata.

## Posljedice i ograničenja

- Ne treba API ključ; troši se kvota pretplate. Kad se kvota potroši, poziv je `FatalError`
  (STOP & REPORT), ne beskonačno ponavljanje.
- Istekla prijava daje `FatalError` s uputom: u svom terminalu pokrenuti `claude` i `/login`.
- `--bare` se ne koristi jer ne čita OAuth prijavu (radi samo s API ključem).
- Ako profesor ne dopusti ovaj način ili osigura API pristup, prelazi se na `--backend api`
  bez promjene ostatka harnessa.

## Provjera

`harness/tests/test_claude_code.py` koristi lažni `claude` program koji stvarno pokreće MCP
server agenta i preko njega zove alate. Provjereno je: zastavice izolacije, ključ maknut iz
okoline, pisanje kroz MCP, odbijeno pisanje izvan `engine/` i čitanje `.env`, odbijeno
prepisivanje testa, blokada je fatalna, korak bez `finish` je prolazna greška s cijenom,
probijen budžet, istekla prijava, timeout i trace pod spanom pokušaja. Pravi CLI prihvaća sve
zastavice (provjereno 6.12.2026.; poziv je stao samo na isteklu prijavu).
