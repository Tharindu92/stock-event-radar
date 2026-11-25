"""Shared helpers for the research scripts."""

# Windows reserves these file names (with any extension): opening "CON.json" reads the console
# and waits forever. Tickers like CON (Concentra) would hang the scripts.
_RESERVED = {"CON", "PRN", "AUX", "NUL"} | {f"COM{i}" for i in range(10)} | {f"LPT{i}" for i in range(10)}


def price_file_name(symbol: str) -> str:
    """Safe file name for a ticker's price file: 'BRK/A' -> 'BRK_A.json', 'CON' -> 'CON_.json'."""
    name = symbol.replace("/", "_")
    if name.upper() in _RESERVED:
        name += "_"
    return name + ".json"
