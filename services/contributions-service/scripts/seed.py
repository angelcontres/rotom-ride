"""Siembra las billeteras por defecto (idempotente).

Uso (desde services/contributions-service/):
    uv run python scripts/seed.py
"""

import sys
from pathlib import Path

sys.path.insert(0, str(Path(__file__).resolve().parents[1]))

from app.core.config import get_settings  # noqa: E402
from app.models.database import get_engine, get_session_factory, init_db  # noqa: E402
from app.services.contributions import seed_default_wallets  # noqa: E402


def main() -> None:
    settings = get_settings()
    engine = get_engine(settings)
    init_db(engine)
    with get_session_factory(engine)() as session:
        count = seed_default_wallets(session)
    print(f"Billeteras semilla procesadas: {count}")


if __name__ == "__main__":
    main()
