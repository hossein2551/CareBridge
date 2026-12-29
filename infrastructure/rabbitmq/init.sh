#!/bin/sh

set -eu

echo "Waiting for RabbitMQ..."

attempt=0

until rabbitmq-diagnostics -q check_running >/dev/null 2>&1
do
    attempt=$((attempt + 1))

    if [ "$attempt" -ge 60 ]; then
        echo "ERROR: RabbitMQ did not start." >&2
        exit 1
    fi

    echo "RabbitMQ is not ready. Retrying..."
    sleep 2
done

echo "RabbitMQ is ready."

echo "Importing CareBridge definitions..."

rabbitmqctl import_definitions /etc/rabbitmq/definitions.json

echo "Waiting for topology verification..."

attempt=0

while [ "$attempt" -lt 30 ]; do

    if rabbitmqctl -q list_exchanges -p / name type durable |
        grep -Eq '^carebridge\.events[[:space:]]+topic[[:space:]]+true$' &&
       rabbitmqctl -q list_queues -p / name durable |
        grep -Eq '^carebridge\.audit[[:space:]]+true$' &&
       rabbitmqctl -q list_queues -p / name durable |
        grep -Eq '^carebridge\.notification[[:space:]]+true$' &&
       rabbitmqctl -q list_bindings -p / source_name destination_name routing_key |
        grep -Eq '^carebridge\.events[[:space:]]+carebridge\.notification[[:space:]]+appointment\.created$' &&
       rabbitmqctl -q list_bindings -p / source_name destination_name routing_key |
        grep -Eq '^carebridge\.events[[:space:]]+carebridge\.audit[[:space:]]+appointment\.#$'
    then
        echo "CareBridge RabbitMQ initialization completed."
        exit 0
    fi

    attempt=$((attempt + 1))

    sleep 2

done

echo "ERROR: RabbitMQ topology verification failed." >&2

exit 1