"""Klase grešaka koje kontroler razlikuje."""


class RetriableError(RuntimeError):
    """Prolazna greška (rate limit, mreža, preopterećenje, odrezan odgovor) — vrijedi pokušati ponovno."""


class FatalError(RuntimeError):
    """Greška koju ponovni pokušaj neće popraviti (krivi ugovor, autentikacija, odbijanje) — odmah stani."""
