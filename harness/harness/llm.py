"""Sloj prema modelu. Kontroler i agenti ovise samo o sučelju LlmBackend, pa se backend može zamijeniti
(pravi Anthropic API, lažni backend u testovima, ili drugi pružatelj ako ga odobri profesor).

Svaki poziv ide u trace: model (traženi i stvarni), tokeni, cache, cijena, latencija, request id, stop_reason.
"""

from __future__ import annotations

import time
from dataclasses import dataclass
from typing import Any, Protocol

from . import models
from .errors import FatalError, RetriableError

FALLBACK_BETA = "server-side-fallback-2026-07-01"
NO_CREDENTIALS = ("nema API vjerodajnica: pokreni `ant auth login` ili upiši ANTHROPIC_API_KEY u .env "
                  "(vidi .env.example). Nijedan zahtjev nije poslan.")


@dataclass
class LlmResponse:
    content: list[Any]
    stop_reason: str
    model: str                       # model koji je stvarno odgovorio (može biti fallback)
    requested_model: str
    input_tokens: int = 0
    output_tokens: int = 0
    cache_read_tokens: int = 0
    cache_write_tokens: int = 0
    cost_usd: float = 0.0
    cost_estimated: bool = False     # True ako stvarni model nije u cjeniku pa je cijena procijenjena
    request_id: str | None = None
    latency_s: float = 0.0
    refusal_category: str | None = None

    def text(self) -> str:
        return "".join(getattr(b, "text", "") for b in self.content if getattr(b, "type", None) == "text")


class LlmBackend(Protocol):
    def create(self, *, model: str, system: str, messages: list[dict], tools: list[dict] | None = None,
               effort: str | None = None, output_schema: dict | None = None,
               max_tokens: int = 16000) -> LlmResponse: ...


def price(requested: str, actual: str, input_t: int, output_t: int, cache_r: int, cache_w: int) -> tuple[float, bool]:
    if models.is_known(actual):
        return models.cost_usd(actual, input_t, output_t, cache_r, cache_w), False
    return models.cost_usd(requested, input_t, output_t, cache_r, cache_w), True


class AnthropicBackend:
    """Pravi poziv Messages API-ja preko službenog SDK-a (beta endpoint zbog server-side fallbacka)."""

    def __init__(self, tracer=None, client=None, timeout_s: float = 600.0) -> None:
        if client is None:
            import anthropic
            client = anthropic.Anthropic(timeout=timeout_s)   # vjerodajnice: ANTHROPIC_API_KEY ili `ant auth login`
        self.client = client
        self.tracer = tracer

    def create(self, *, model, system, messages, tools=None, effort=None, output_schema=None, max_tokens=16000):
        import anthropic

        output_config: dict[str, Any] = {"effort": effort or models.DEFAULT_EFFORT.get(model, "medium")}
        if output_schema is not None:
            output_config["format"] = {"type": "json_schema", "schema": output_schema}
        params: dict[str, Any] = {
            "model": model,
            "max_tokens": max_tokens,
            "system": system,
            "messages": messages,
            "output_config": output_config,
            "cache_control": {"type": "ephemeral"},   # automatski cache zadnjeg bloka (dugi tool loopovi)
        }
        if tools:
            params["tools"] = tools
        if models.info(model).server_fallback:
            params["betas"] = [FALLBACK_BETA]
            params["fallbacks"] = "default"

        t0 = time.monotonic()
        try:
            resp = self.client.beta.messages.create(**params)
        except (anthropic.RateLimitError, anthropic.APIConnectionError, anthropic.InternalServerError) as e:
            self._trace_error(model, e, "retriable", t0)
            raise RetriableError(f"{type(e).__name__}: {e}") from e
        except (anthropic.AuthenticationError, anthropic.PermissionDeniedError, anthropic.BadRequestError,
                anthropic.NotFoundError) as e:
            self._trace_error(model, e, "fatal", t0)
            raise FatalError(f"{type(e).__name__}: {e}") from e
        except anthropic.APIStatusError as e:
            cls = "retriable" if e.status_code >= 500 or e.status_code == 529 else "fatal"
            self._trace_error(model, e, cls, t0)
            raise (RetriableError if cls == "retriable" else FatalError)(f"{type(e).__name__}: {e}") from e
        except anthropic.AnthropicError as e:      # ostale greške SDK-a — ponavljanje ne pomaže
            self._trace_error(model, e, "fatal", t0)
            raise FatalError(f"{type(e).__name__}: {e}") from e
        except TypeError as e:                     # SDK ne nalazi vjerodajnice (prije slanja zahtjeva)
            if "authentication" not in str(e).lower():
                raise
            self._trace_error(model, e, "fatal", t0)
            raise FatalError(NO_CREDENTIALS) from e

        u = resp.usage
        it, ot = u.input_tokens or 0, u.output_tokens or 0
        cr = getattr(u, "cache_read_input_tokens", 0) or 0
        cw = getattr(u, "cache_creation_input_tokens", 0) or 0
        cost, est = price(model, resp.model, it, ot, cr, cw)
        details = getattr(resp, "stop_details", None)
        out = LlmResponse(
            content=list(resp.content), stop_reason=resp.stop_reason, model=resp.model, requested_model=model,
            input_tokens=it, output_tokens=ot, cache_read_tokens=cr, cache_write_tokens=cw,
            cost_usd=cost, cost_estimated=est, request_id=getattr(resp, "_request_id", None),
            latency_s=round(time.monotonic() - t0, 3),
            refusal_category=getattr(details, "category", None) if details else None,
        )
        trace_llm(self.tracer, out)
        return out

    def _trace_error(self, model, e, cls, t0) -> None:
        if self.tracer is not None:
            self.tracer.event("llm_call", requested_model=model, ok=False, error_class=cls,
                              error=f"{type(e).__name__}: {e}"[:500], latency_s=round(time.monotonic() - t0, 3))


def trace_llm(tracer, r: LlmResponse) -> None:
    if tracer is None:
        return
    tracer.event("llm_call", ok=True, requested_model=r.requested_model, model=r.model,
                 fallback=r.model != r.requested_model, stop_reason=r.stop_reason,
                 input_tokens=r.input_tokens, output_tokens=r.output_tokens,
                 cache_read_tokens=r.cache_read_tokens, cache_write_tokens=r.cache_write_tokens,
                 cost_usd=round(r.cost_usd, 6), cost_estimated=r.cost_estimated,
                 latency_s=r.latency_s, request_id=r.request_id, refusal_category=r.refusal_category)
