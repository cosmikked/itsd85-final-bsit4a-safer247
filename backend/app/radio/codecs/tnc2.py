from __future__ import annotations


def format_tnc2(
    source: str,
    destination: str,
    digipeaters: tuple[str, ...],
    info: str,
) -> str:
    """Format AX.25 header fields and info payload as a TNC2 monitoring string."""
    via = "".join(f",{d}" for d in digipeaters)
    return f"{source}>{destination}{via}:{info}"
