"""Modeli, cijene i politika odabira modela po vrsti koraka."""

from __future__ import annotations

from dataclasses import dataclass
from enum import Enum


class Tier(str, Enum):
    FAST = "fast"        # mehanički posao
    MID = "mid"          # većina koraka
    STRONG = "strong"    # tihe zamke (NULL, precedencija, joinovi, indeksi)


@dataclass(frozen=True)
class ModelInfo:
    model_id: str
    tier: Tier | None
    input_usd_per_mtok: float
    output_usd_per_mtok: float
    cache_read_usd_per_mtok: float
    server_fallback: bool = False      # podržava li server-side fallback kod odbijanja

    @property
    def cache_write_usd_per_mtok(self) -> float:
        return self.input_usd_per_mtok * 1.25     # 5-minutni cache


MODELS: dict[Tier, ModelInfo] = {
    Tier.FAST: ModelInfo("claude-haiku-5-5", Tier.FAST, 0.10, 0.50, 0.01),
    Tier.MID: ModelInfo("claude-sonnet-5-5", Tier.MID, 2.00, 10.00, 0.10, server_fallback=True),
    Tier.STRONG: ModelInfo("claude-opus-5-5", Tier.STRONG, 4.00, 20.00, 0.20, server_fallback=True),
}

# Modeli na koje server može prebaciti zahtjev nakon odbijanja (fallback) — samo za izračun cijene.
_FALLBACK_ONLY = [
    ModelInfo("claude-opus-5", None, 5.00, 25.00, 0.50),
    ModelInfo("claude-opus-4-8", None, 5.00, 25.00, 0.50),
    ModelInfo("claude-sonnet-5", None, 2.00, 10.00, 0.20),
]

_BY_ID = {m.model_id: m for m in [*MODELS.values(), *_FALLBACK_ONLY]}
_ORDER = [Tier.FAST, Tier.MID, Tier.STRONG]


def info(model_id: str) -> ModelInfo:
    try:
        return _BY_ID[model_id]
    except KeyError:
        raise ValueError(f"nepoznat model: {model_id}") from None


def is_known(model_id: str) -> bool:
    return model_id in _BY_ID


def cost_usd(model_id: str, input_tokens: int, output_tokens: int,
             cache_read_tokens: int = 0, cache_write_tokens: int = 0) -> float:
    m = info(model_id)
    return (input_tokens * m.input_usd_per_mtok
            + output_tokens * m.output_usd_per_mtok
            + cache_read_tokens * m.cache_read_usd_per_mtok
            + cache_write_tokens * m.cache_write_usd_per_mtok) / 1_000_000


def escalate(model_id: str) -> str:
    """Sljedeći jači model; najjači ostaje isti."""
    tier = info(model_id).tier
    if tier is None:
        raise ValueError(f"model {model_id} nije u politici odabira")
    i = _ORDER.index(tier)
    return MODELS[_ORDER[min(i + 1, len(_ORDER) - 1)]].model_id


def model_for_attempt(base_model: str, attempt: int, escalate_after: int = 2) -> str:
    """Pokušaji 1..escalate_after idu na zadani model, nakon toga jedan stupanj jače."""
    if attempt <= escalate_after:
        return base_model
    return escalate(base_model)


# Effort po modelu: Opus 5.5 ima zadani 'medium', pa ga postavljamo eksplicitno.
DEFAULT_EFFORT = {
    "claude-haiku-5-5": "medium",
    "claude-sonnet-5-5": "medium",
    "claude-opus-5-5": "high",
}
