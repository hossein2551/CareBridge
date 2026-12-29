#!/bin/sh

set -eu

fail() {
    echo "ERROR: $1" >&2
    exit 1
}

rabbitmq-diagnostics -q check_running >/dev/null ||
    fail "RabbitMQ is not running."

rabbitmq-diagnostics -q check_local_alarms >/dev/null ||
    fail "RabbitMQ has active resource alarms or alarm check failed."

exchanges=$(rabbitmqctl -q list_exchanges -p / name type durable) ||
    fail "Unable to list exchanges."

queues=$(rabbitmqctl -q list_queues -p / name durable) ||
    fail "Unable to list queues."

bindings=$(rabbitmqctl -q list_bindings -p / source_name destination_name routing_key) ||
    fail "Unable to list bindings."

printf '%s\n' "$exchanges" |
    grep -Eq '^carebridge\.events[[:space:]]+topic[[:space:]]+true$' ||
    fail "Required exchange carebridge.events is missing or invalid."

printf '%s\n' "$queues" |
    grep -Eq '^carebridge\.audit[[:space:]]+true$' ||
    fail "Required queue carebridge.audit is missing or invalid."

printf '%s\n' "$queues" |
    grep -Eq '^carebridge\.notification[[:space:]]+true$' ||
    fail "Required queue carebridge.notification is missing or invalid."

printf '%s\n' "$bindings" |
    grep -Eq '^carebridge\.events[[:space:]]+carebridge\.audit[[:space:]]+appointment\.#$' ||
    fail "Required audit binding is missing."

printf '%s\n' "$bindings" |
    grep -Eq '^carebridge\.events[[:space:]]+carebridge\.notification[[:space:]]+appointment\.created$' ||
    fail "Required notification binding is missing."

echo "CareBridge RabbitMQ is healthy."