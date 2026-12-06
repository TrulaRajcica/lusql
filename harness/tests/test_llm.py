"""AnthropicBackend bez mreže: lažni klijent hvata parametre i glumi odgovore/greške SDK-a."""

from types import SimpleNamespace

import anthropic
import httpx2
import pytest

from harness.errors import FatalError, RetriableError
from harness.llm import AnthropicBackend
from harness.trace import Tracer


class FakeClient:
    def __init__(self, result):
        self.result = result
        self.params = None
        self.beta = SimpleNamespace(messages=SimpleNamespace(create=self._create))

    def _create(self, **params):
        self.params = params
        if isinstance(self.result, BaseException):
            raise self.result
        return self.result


def response(model="claude-sonnet-5-5", stop="end_turn", it=1000, ot=100, cr=0, cw=0):
    usage = SimpleNamespace(input_tokens=it, output_tokens=ot, cache_read_input_tokens=cr,
                            cache_creation_input_tokens=cw)
    return SimpleNamespace(content=[SimpleNamespace(type="text", text="bok")], stop_reason=stop, model=model,
                           usage=usage, stop_details=None, _request_id="req_1")


def api_error(cls, status):
    req = httpx2.Request("POST", "https://api.anthropic.com/v1/messages")
    return cls("greška", response=httpx2.Response(status, request=req), body=None)


def call(client, model="claude-sonnet-5-5", tracer=None, **kw):
    return AnthropicBackend(tracer=tracer, client=client).create(
        model=model, system="s", messages=[{"role": "user", "content": "x"}], **kw)


def test_sonnet_i_opus_imaju_fallback_haiku_nema():
    c = FakeClient(response())
    call(c, "claude-sonnet-5-5")
    assert c.params["fallbacks"] == "default" and c.params["betas"] == ["server-side-fallback-2026-07-01"]
    c = FakeClient(response("claude-haiku-5-5"))
    call(c, "claude-haiku-5-5")
    assert "fallbacks" not in c.params and "betas" not in c.params


def test_effort_cache_i_alati():
    c = FakeClient(response("claude-opus-5-5"))
    call(c, "claude-opus-5-5", tools=[{"name": "t"}])
    assert c.params["output_config"] == {"effort": "high"}
    assert c.params["cache_control"] == {"type": "ephemeral"}
    assert c.params["tools"] == [{"name": "t"}]
    assert "thinking" not in c.params and "temperature" not in c.params


def test_strukturirani_izlaz():
    c = FakeClient(response())
    call(c, output_schema={"type": "object"})
    assert c.params["output_config"]["format"] == {"type": "json_schema", "schema": {"type": "object"}}


def test_cijena_i_trace(tmp_path):
    tr = Tracer(tmp_path, run_id="r")
    r = call(FakeClient(response(it=1_000_000, ot=100_000)), tracer=tr)
    assert r.cost_usd == pytest.approx(3.0) and r.request_id == "req_1" and not r.cost_estimated
    ev = [e for e in tr.read() if e["kind"] == "llm_call"][0]
    assert ev["model"] == "claude-sonnet-5-5" and ev["fallback"] is False and ev["input_tokens"] == 1_000_000


def test_fallback_na_nepoznat_model_procjenjuje_cijenu():
    r = call(FakeClient(response(model="claude-nepoznat-9")))
    assert r.model == "claude-nepoznat-9" and r.cost_estimated is True


@pytest.mark.parametrize("err,expected", [
    (api_error(anthropic.RateLimitError, 429), RetriableError),
    (api_error(anthropic.InternalServerError, 500), RetriableError),
    (api_error(anthropic.AuthenticationError, 401), FatalError),
    (api_error(anthropic.BadRequestError, 400), FatalError),
    (api_error(anthropic.NotFoundError, 404), FatalError),
])
def test_klasifikacija_gresaka(err, expected, tmp_path):
    tr = Tracer(tmp_path, run_id="r")
    with pytest.raises(expected):
        call(FakeClient(err), tracer=tr)
    ev = [e for e in tr.read() if e["kind"] == "llm_call"][0]
    assert ev["ok"] is False and ev["error_class"] == ("retriable" if expected is RetriableError else "fatal")


def test_bez_vjerodajnica_jasna_fatalna_greska():
    err = TypeError('"Could not resolve authentication method. Expected one of api_key, auth_token"')
    with pytest.raises(FatalError, match="ant auth login"):
        call(FakeClient(err))


def test_ostali_typeerror_nije_skriven():
    with pytest.raises(TypeError):
        call(FakeClient(TypeError("bug u našem kodu")))


def test_mrezna_greska_je_prolazna():
    err = anthropic.APIConnectionError(request=httpx2.Request("POST", "https://api.anthropic.com"))
    with pytest.raises(RetriableError):
        call(FakeClient(err))
