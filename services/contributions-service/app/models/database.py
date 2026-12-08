"""Engine/sesión SQLAlchemy y creación de tablas del esquema propio."""

from sqlalchemy import create_engine, event
from sqlalchemy.orm import DeclarativeBase, sessionmaker
from sqlalchemy.pool import StaticPool

from app.core.config import Settings


class Base(DeclarativeBase):
    pass


def get_engine(settings: Settings):
    url = settings.effective_database_url
    if url.startswith("sqlite") and ":memory:" in url or url == "sqlite://":
        return create_engine(
            url,
            connect_args={"check_same_thread": False},
            poolclass=StaticPool,
            future=True,
        )

    engine = create_engine(url, pool_pre_ping=True, future=True)

    if url.startswith("postgresql"):
        schema = settings.db_schema

        @event.listens_for(engine, "connect")
        def _set_search_path(dbapi_connection, _record):
            cursor = dbapi_connection.cursor()
            try:
                cursor.execute(f'SET search_path TO "{schema}"')
            finally:
                cursor.close()

    return engine


def get_session_factory(engine):
    return sessionmaker(bind=engine, expire_on_commit=False, future=True)


def init_db(engine) -> None:
    # Importa los modelos para registrarlos en Base.metadata.
    from app.models import contribution, processed_event, wallet  # noqa: F401

    Base.metadata.create_all(engine)
