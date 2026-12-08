package config

import (
	"fmt"
	"net/url"
	"os"
	"strconv"
	"strings"
)

// Config holds runtime configuration loaded from environment variables.
type Config struct {
	PostgresHost     string
	PostgresPort     int
	PostgresDB       string
	GeoDBUser        string
	GeoDBPassword    string
	RabbitMQHost     string
	RabbitMQPort     int
	RabbitMQUser     string
	RabbitMQPassword string
	RabbitMQVHost    string
	RabbitMQExchange string
	GRPCPort         int
	ConsumerEnabled  bool
	ConsumerPrefetch int
}

// Load reads environment variables with defaults matching .env.example and docker-compose.yml.
func Load() Config {
	return Config{
		PostgresHost:     getEnv("POSTGRES_HOST", "localhost"),
		PostgresPort:     getEnvInt("POSTGRES_PORT", 5432),
		PostgresDB:       getEnv("POSTGRES_DB", "carbook"),
		GeoDBUser:        getEnv("GEO_DB_USER", "geo_user"),
		GeoDBPassword:    getEnv("GEO_DB_PASSWORD", "CHANGE_ME_GEO"),
		RabbitMQHost:     getEnv("RABBITMQ_HOST", "localhost"),
		RabbitMQPort:     getEnvInt("RABBITMQ_PORT", 5672),
		RabbitMQUser:     getEnv("RABBITMQ_USER", "carbook_mq"),
		RabbitMQPassword: getEnv("RABBITMQ_PASSWORD", "CHANGE_ME_MQ"),
		RabbitMQVHost:    getEnv("RABBITMQ_VHOST", "/"),
		RabbitMQExchange: getEnv("RABBITMQ_EXCHANGE", "carpool.events"),
		GRPCPort:         getEnvInt("GRPC_PORT", 9090),
		ConsumerEnabled:  getEnvBool("CONSUMER_ENABLED", true),
		ConsumerPrefetch: getEnvInt("CONSUMER_PREFETCH", 10),
	}
}

// PostgresDSN returns a PostgreSQL connection string scoped to geo_schema.
func (c Config) PostgresDSN() string {
	u := &url.URL{
		Scheme: "postgres",
		User:   url.UserPassword(c.GeoDBUser, c.GeoDBPassword),
		Host:   fmt.Sprintf("%s:%d", c.PostgresHost, c.PostgresPort),
		Path:   "/" + c.PostgresDB,
	}
	q := u.Query()
	q.Set("sslmode", "disable")
	q.Set("search_path", "geo_schema")
	u.RawQuery = q.Encode()
	return u.String()
}

// RabbitMQURL returns the AMQP connection URL.
func (c Config) RabbitMQURL() string {
	vhost := strings.TrimPrefix(c.RabbitMQVHost, "/")
	u := &url.URL{
		Scheme: "amqp",
		User:   url.UserPassword(c.RabbitMQUser, c.RabbitMQPassword),
		Host:   fmt.Sprintf("%s:%d", c.RabbitMQHost, c.RabbitMQPort),
		Path:   "/" + vhost,
	}
	return u.String()
}

func getEnv(key, fallback string) string {
	if v := strings.TrimSpace(os.Getenv(key)); v != "" {
		return v
	}
	return fallback
}

func getEnvInt(key string, fallback int) int {
	v := strings.TrimSpace(os.Getenv(key))
	if v == "" {
		return fallback
	}
	parsed, err := strconv.Atoi(v)
	if err != nil {
		return fallback
	}
	return parsed
}

func getEnvBool(key string, fallback bool) bool {
	v := strings.TrimSpace(os.Getenv(key))
	if v == "" {
		return fallback
	}
	parsed, err := strconv.ParseBool(v)
	if err != nil {
		return fallback
	}
	return parsed
}
