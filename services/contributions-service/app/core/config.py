"""Configuración del servicio desde variables de entorno.

En Compose llegan POSTGRES_HOST/PORT/DB y CONTRIBUTIONS_DB_* (ver
`.env.example` de la raíz). La URL completa solo se usa en tests
(`DATABASE_URL=sqlite://`).
"""

from functools import lru_cache
from urllib.parse import quote_plus

from pydantic import Field
from pydantic_settings import BaseSettings, SettingsConfigDict


class Settings(BaseSettings):
    model_config = SettingsConfigDict(
        env_file=".env", env_file_encoding="utf-8", extra="ignore"
    )

    app_name: str = "contributions-service"

    postgres_host: str = "localhost"
    postgres_port: int = 5432
    postgres_db: str = "carbook"
    contributions_db_user: str = "contributions_user"
    contributions_db_password: str = "CHANGE_ME_CONTRIBUTIONS"

    # Esquema propio (rol contributions_user ya nace con este search_path
    # por el init del CBK-02; lo reforzamos en la conexión).
    db_schema: str = Field(
        default="contributions_schema", pattern=r"^[a-z_][a-z0-9_]*$"
    )

    database_url: str | None = None

    # RabbitMQ (consumidor CBK-12; en Compose llega por entorno)
    rabbitmq_host: str = "localhost"
    rabbitmq_port: int = 5672
    rabbitmq_user: str = "carbook_mq"
    rabbitmq_password: str = "CHANGE_ME_MQ"
    rabbitmq_vhost: str = "/"
    rabbitmq_exchange: str = "carpool.events"
    consumer_enabled: bool = True
    consumer_prefetch: int = 10

    create_tables: bool = True
    seed_on_startup: bool = True

    # Observabilidad (CBK-19 · OpenTelemetry + Jaeger)
    otel_enabled: bool = False
    otel_exporter_otlp_endpoint: str | None = None

    @property
    def effective_database_url(self) -> str:
        if self.database_url:
            return self.database_url
        user = quote_plus(self.contributions_db_user)
        password = quote_plus(self.contributions_db_password)
        return (
            f"postgresql+psycopg://{user}:{password}"
            f"@{self.postgres_host}:{self.postgres_port}/{self.postgres_db}"
        )


@lru_cache
def get_settings() -> Settings:
    return Settings()
