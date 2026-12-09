use std::time::Duration;

use futures_util::StreamExt;
use lapin::{
    options::{
        BasicAckOptions, BasicConsumeOptions, BasicNackOptions, BasicQosOptions,
        ExchangeDeclareOptions, QueueBindOptions, QueueDeclareOptions,
    },
    types::{AMQPValue, FieldTable},
    Connection, ConnectionProperties, ExchangeKind,
};
use sqlx::PgPool;
use tokio::sync::broadcast;
use tracing::{error, info, warn};

use crate::{
    config::Config,
    db,
    model::{parse_event, AuditEvent},
};

const AUDIT_QUEUE: &str = "audit.all-events.q";
const AUDIT_DLQ: &str = "audit.all-events.dlq";
const DLX_EXCHANGE: &str = "carpool.dlx";

pub async fn run_consumer(
    cfg: Config,
    pool: PgPool,
    tx: broadcast::Sender<AuditEvent>,
) {
    loop {
        if let Err(err) = consume_once(&cfg, &pool, &tx).await {
            warn!(error = %err, "audit consumer disconnected; retrying in 2s");
        }
        tokio::time::sleep(Duration::from_secs(2)).await;
    }
}

async fn consume_once(
    cfg: &Config,
    pool: &PgPool,
    tx: &broadcast::Sender<AuditEvent>,
) -> Result<(), Box<dyn std::error::Error + Send + Sync>> {
    let conn = Connection::connect(&cfg.rabbitmq_url(), ConnectionProperties::default()).await?;
    let channel = conn.create_channel().await?;

    declare_topology(&channel, &cfg.rabbitmq_exchange).await?;
    channel.basic_qos(20, BasicQosOptions::default()).await?;

    let mut consumer = channel
        .basic_consume(
            AUDIT_QUEUE,
            "audit-stream-service",
            BasicConsumeOptions::default(),
            FieldTable::default(),
        )
        .await?;

    info!(queue = AUDIT_QUEUE, "audit-stream-service consuming all carpool.events");

    while let Some(delivery_res) = consumer.next().await {
        let delivery = delivery_res?;
        let routing_key = delivery.routing_key.as_str();

        match parse_event(&delivery.data, routing_key, delivery.properties.headers().as_ref()) {
            Ok(event) => match db::insert_event_idempotent(pool, &event).await {
                Ok(inserted) => {
                    if !inserted {
                        // Duplicado por reintento: conservar la metadata más reciente.
                        db::update_retry_metadata(
                            pool,
                            event.event_id,
                            event.retry_count,
                            event.x_death_count,
                        )
                        .await
                        .ok();
                    }
                    delivery.ack(BasicAckOptions::default()).await?;
                    if inserted {
                        let _ = tx.send(event.clone());
                    }
                    info!(
                        correlation_id = %event.correlation_id,
                        event_id = %event.event_id,
                        event_type = %event.event_type,
                        inserted,
                        "audit event recorded"
                    );
                }
                Err(db_err) => {
                    error!(
                        correlation_id = %event.correlation_id,
                        event_id = %event.event_id,
                        error = %db_err,
                        "failed to persist audit event; requeueing"
                    );
                    delivery
                        .nack(BasicNackOptions {
                            multiple: false,
                            requeue: true,
                        })
                        .await?;
                }
            },
            Err(reason) => {
                error!(routing_key, reason = %reason, "invalid audit message routed to DLQ");
                delivery
                    .nack(BasicNackOptions {
                        multiple: false,
                        requeue: false,
                    })
                    .await?;
            }
        }
    }

    Ok(())
}

async fn declare_topology(
    channel: &lapin::Channel,
    main_exchange: &str,
) -> Result<(), lapin::Error> {
    channel
        .exchange_declare(
            DLX_EXCHANGE,
            ExchangeKind::Direct,
            ExchangeDeclareOptions {
                durable: true,
                ..Default::default()
            },
            FieldTable::default(),
        )
        .await?;

    channel
        .exchange_declare(
            main_exchange,
            ExchangeKind::Topic,
            ExchangeDeclareOptions {
                durable: true,
                ..Default::default()
            },
            FieldTable::default(),
        )
        .await?;

    let mut q_args = FieldTable::default();
    q_args.insert(
        "x-dead-letter-exchange".into(),
        AMQPValue::LongString(DLX_EXCHANGE.into()),
    );
    q_args.insert(
        "x-dead-letter-routing-key".into(),
        AMQPValue::LongString(AUDIT_DLQ.into()),
    );

    channel
        .queue_declare(
            AUDIT_QUEUE,
            QueueDeclareOptions {
                durable: true,
                ..Default::default()
            },
            q_args,
        )
        .await?;

    channel
        .queue_declare(
            AUDIT_DLQ,
            QueueDeclareOptions {
                durable: true,
                ..Default::default()
            },
            FieldTable::default(),
        )
        .await?;

    channel
        .queue_bind(
            AUDIT_QUEUE,
            main_exchange,
            "#",
            QueueBindOptions::default(),
            FieldTable::default(),
        )
        .await?;

    channel
        .queue_bind(
            AUDIT_DLQ,
            DLX_EXCHANGE,
            AUDIT_DLQ,
            QueueBindOptions::default(),
            FieldTable::default(),
        )
        .await?;

    Ok(())
}
