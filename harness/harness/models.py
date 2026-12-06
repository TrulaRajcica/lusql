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
    tier: Tier
    input_usd_per_mtok: float
    output_usd_per_mtok: float


MODELS: dict[Tier, ModelInfo] = {
    Tier.FAST: ModelInfo("claude-haiku-5-5", Tier.FAST, 0.10, 0.50),
    Tier.MID: ModelInfo("claude-sonnet-5-5", Tier.MID, 2.00, 10.00),
    Tier.STRONG: ModelInfo("claude-opus-5-5", Tier.STRONG, 4.00, 20.00),
}

_BY_ID = {m.model_id: m for m in MODELS.values()}
_ORDER = [Tier.FAST, Tier.MID, Tier.STRONG]


def info(model_id: str) -> ModelInfo:
    try:
        return _BY_ID[model_id]
    except KeyError:
        raise ValueError(f"nepoznat model: {model_id}") from None


def cost_usd(model_id: str, input_tokens: int, output_tokens: int) -> float:
    m = info(model_id)
    return (input_tokens * m.input_usd_per_mtok + output_tokens * m.output_usd_per_mtok) / 1_000_000


def escalate(model_id: str) -> str:
    """Sljedeći jači model; najjači ostaje isti."""
    i = _ORDER.index(info(model_id).tier)
    return MODELS[_ORDER[min(i + 1, len(_ORDER) - 1)]].model_id


def model_for_attempt(base_model: str, attempt: int, escalate_after: int = 2) -> str:
    """Pokušaji 1..escalate_after idu na zadani model, nakon toga jedan stupanj jače."""
    if attempt <= escalate_after:
        return base_model
    return escalate(base_model)
