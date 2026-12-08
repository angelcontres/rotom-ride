"""Instrumentación OpenTelemetry para FastAPI y propagación W3C en RabbitMQ (CBK-19)."""

from typing import Any

from fastapi import FastAPI
from opentelemetry import propagate, trace
from opentelemetry.exporter.otlp.proto.grpc.trace_exporter import OTLPSpanExporter
from opentelemetry.instrumentation.fastapi import FastAPIInstrumentor
from opentelemetry.sdk.resources import SERVICE_NAME, Resource
from opentelemetry.sdk.trace import TracerProvider
from opentelemetry.sdk.trace.export import BatchSpanProcessor

from app.core.config import Settings

_TRACER_CONFIGURED = False


def setup_telemetry(app: FastAPI, settings: Settings) -> None:
    """Configura TracerProvider OTLP e instrumentación FastAPI cuando otel_enabled=True."""
    global _TRACER_CONFIGURED
    if not settings.otel_enabled or not settings.otel_exporter_otlp_endpoint:
        return

    if not _TRACER_CONFIGURED:
        resource = Resource(attributes={SERVICE_NAME: settings.app_name})
        provider = TracerProvider(resource=resource)
        exporter = OTLPSpanExporter(
            endpoint=settings.otel_exporter_otlp_endpoint,
            insecure=True,
        )
        provider.add_span_processor(BatchSpanProcessor(exporter))
        trace.set_tracer_provider(provider)
        _TRACER_CONFIGURED = True

    FastAPIInstrumentor.instrument_app(app)


def extract_trace_context(headers: dict[str, Any] | None, fallback_traceparent: str | None = None):
    """Extrae el contexto W3C (traceparent) desde headers AMQP o sobre JSON."""
    carrier: dict[str, str] = {}
    if headers:
        for key, value in headers.items():
            if isinstance(value, str):
                carrier[key.lower()] = value
    if "traceparent" not in carrier and fallback_traceparent:
        carrier["traceparent"] = fallback_traceparent
    return propagate.extract(carrier)


def current_traceparent(fallback: str | None = None) -> str | None:
    """Serializa el span activo como cabecera W3C traceparent."""
    carrier: dict[str, str] = {}
    propagate.inject(carrier)
    return carrier.get("traceparent") or fallback
