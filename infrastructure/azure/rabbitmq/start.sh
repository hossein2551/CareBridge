#!/bin/sh

set -eu

if [ "$(id -u)" = "0" ]; then
    chown rabbitmq:rabbitmq /var/lib/rabbitmq
    exec gosu rabbitmq "$0" "$@"
fi

: "${RABBITMQ_DEFAULT_USER:?RabbitMQ username required}"
: "${RABBITMQ_DEFAULT_PASS:?RabbitMQ password required}"

(
    if ! sh /opt/carebridge/init.sh; then
        echo "RabbitMQ initialization failed." >&2
        kill -TERM 1
        exit 1
    fi
) &

exec /usr/local/bin/docker-entrypoint.sh "$@"
