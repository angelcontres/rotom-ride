use std::env;

#[derive(Clone, Debug)]
pub struct Config {
    pub postgres_host: String,
    pub postgres_port: u16,
    pub postgres_db: String,
    pub audit_db_user: String,
    pub audit_db_password: String,
    pub rabbitmq_host: String,
    pub rabbitmq_port: u16,
    pub rabbitmq_user: String,
    pub rabbitmq_password: String,
    pub rabbitmq_exchange: String,
    pub audit_port: u16,
    // CBK-26: destinos del monitoreo real (overview). Defaults = DNS de Compose.
    pub rides_base_url: String,
    pub contributions_base_url: String,
    pub route_matcher_host: String,
    pub route_matcher_port: u16,
    pub rabbitmq_management_base_url: String,
}

impl Config {
    pub fn from_env() -> Self {
        Self {
            postgres_host: get_env("POSTGRES_HOST", "localhost"),
            postgres_port: get_env_u16("POSTGRES_PORT", 5432),
            postgres_db: get_env("POSTGRES_DB", "carbook"),
            audit_db_user: get_env("AUDIT_DB_USER", "audit_user"),
            audit_db_password: get_env("AUDIT_DB_PASSWORD", "CHANGE_ME_AUDIT"),
            rabbitmq_host: get_env("RABBITMQ_HOST", "localhost"),
            rabbitmq_port: get_env_u16("RABBITMQ_PORT", 5672),
            rabbitmq_user: get_env("RABBITMQ_USER", "carbook_mq"),
            rabbitmq_password: get_env("RABBITMQ_PASSWORD", "CHANGE_ME_MQ"),
            rabbitmq_exchange: get_env("RABBITMQ_EXCHANGE", "carpool.events"),
            audit_port: get_env_u16("AUDIT_PORT", 8090),
            rides_base_url: get_env("RIDES_BASE_URL", "http://rides-service:8081"),
            contributions_base_url: get_env(
                "CONTRIBUTIONS_BASE_URL",
                "http://contributions-service:8000",
            ),
            route_matcher_host: get_env("ROUTE_MATCHER_HOST", "route-matcher-service"),
            route_matcher_port: get_env_u16("ROUTE_MATCHER_PORT", 9090),
            rabbitmq_management_base_url: get_env(
                "RABBITMQ_MANAGEMENT_BASE_URL",
                "http://rabbitmq:15672",
            ),
        }
    }

    pub fn postgres_url(&self) -> String {
        format!(
            "postgres://{}:{}@{}:{}/{}",
            self.audit_db_user,
            self.audit_db_password,
            self.postgres_host,
            self.postgres_port,
            self.postgres_db
        )
    }

    pub fn rabbitmq_url(&self) -> String {
        format!(
            "amqp://{}:{}@{}:{}/%2f",
            self.rabbitmq_user, self.rabbitmq_password, self.rabbitmq_host, self.rabbitmq_port
        )
    }
}

fn get_env(key: &str, fallback: &str) -> String {
    env::var(key)
        .ok()
        .map(|v| v.trim().to_string())
        .filter(|v| !v.is_empty())
        .unwrap_or_else(|| fallback.to_string())
}

fn get_env_u16(key: &str, fallback: u16) -> u16 {
    env::var(key)
        .ok()
        .and_then(|v| v.trim().parse::<u16>().ok())
        .unwrap_or(fallback)
}
