from app.core.config import Settings
from app.models.database import get_engine, get_session_factory, init_db
from app.repositories.wallets import WalletRepository
from app.services.contributions import seed_default_wallets


def test_seed_es_idempotente():
    settings = Settings(
        database_url="sqlite://",
        create_tables=True,
        seed_on_startup=False,
    )
    engine = get_engine(settings)
    init_db(engine)

    session_factory = get_session_factory(engine)
    with session_factory() as session:
        seed_default_wallets(session)
        # Segunda pasada: no duplica ni altera saldos.
        seed_default_wallets(session)

        repository = WalletRepository(session)
        ana = repository.get_by_student_id("student-ana")
        luis = repository.get_by_student_id("student-luis")

    assert ana is not None and ana.balance_cents == 500
    assert luis is not None and luis.balance_cents == 50
