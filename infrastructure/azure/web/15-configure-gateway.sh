#!/bin/sh

set -eu

: "${CORE_BACKEND_URL:?Core backend URL required}"
: "${AUDIT_BACKEND_URL:?Audit backend URL required}"

AZURE_DNS_RESOLVER=$(awk '/^nameserver / {print $2; exit}' /etc/resolv.conf)

: "${AZURE_DNS_RESOLVER:?DNS resolver required}"

export AZURE_DNS_RESOLVER

envsubst '${AZURE_DNS_RESOLVER} ${CORE_BACKEND_URL} ${AUDIT_BACKEND_URL}' \
    < /opt/carebridge/default.conf.template \
    > /etc/nginx/conf.d/default.conf

nginx -t
