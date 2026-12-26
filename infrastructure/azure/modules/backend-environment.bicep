param postgresFqdn string
param rabbitmqHost string
param keycloakUrl string
param webOrigin string

var rabbitmqEnvironment = [
  {
    name: 'RABBITMQ_HOST'
    value: rabbitmqHost
  }
  {
    name: 'RABBITMQ_PORT'
    value: '5672'
  }
  {
    name: 'RABBITMQ_USER'
    value: 'carebridge'
  }
  {
    name: 'RABBITMQ_PASSWORD'
    secretRef: 'rabbitmq-password'
  }
]

var commonEnvironment = [
  {
    name: 'QUARKUS_DATASOURCE_JDBC_MAX_SIZE'
    value: '5'
  }
  {
    name: 'JAVA_OPTS_APPEND'
    value: '-Xms64m -Xmx192m -XX:ActiveProcessorCount=2'
  }
  {
    name: 'OTEL_SDK_DISABLED'
    value: 'true'
  }
]

output apiEnvironment array = concat(commonEnvironment, rabbitmqEnvironment, [
  {
    name: 'QUARKUS_HTTP_HOST'
    value: '0.0.0.0'
  }
  {
    name: 'QUARKUS_HTTP_PORT'
    value: '8080'
  }
  {
    name: 'QUARKUS_DATASOURCE_USERNAME'
    value: 'carebridge_user'
  }
  {
    name: 'QUARKUS_DATASOURCE_PASSWORD'
    secretRef: 'api-db-password'
  }
  {
    name: 'QUARKUS_DATASOURCE_JDBC_URL'
    value: 'jdbc:postgresql://${postgresFqdn}:5432/carebridge_db?sslmode=verify-full&sslrootcert=/etc/pki/tls/certs/ca-bundle.crt'
  }
  {
    name: 'QUARKUS_OIDC_AUTH_SERVER_URL'
    value: '${keycloakUrl}/realms/carebridge'
  }
  {
    name: 'QUARKUS_HTTP_CORS_ORIGINS'
    value: webOrigin
  }
  {
    name: 'OUTBOX_PUBLISHER_ENABLED'
    value: 'true'
  }
])

output notificationEnvironment array = concat(commonEnvironment, rabbitmqEnvironment, [
  {
    name: 'NOTIFICATION_HTTP_HOST'
    value: '0.0.0.0'
  }
  {
    name: 'NOTIFICATION_HTTP_PORT'
    value: '8081'
  }
  {
    name: 'NOTIFICATION_DB_USER'
    value: 'carebridge_notification_user'
  }
  {
    name: 'NOTIFICATION_DB_PASSWORD'
    secretRef: 'notification-db-password'
  }
  {
    name: 'NOTIFICATION_DB_URL'
    value: 'jdbc:postgresql://${postgresFqdn}:5432/carebridge_notification_db?sslmode=verify-full&sslrootcert=/etc/pki/tls/certs/ca-bundle.crt'
  }
  {
    name: 'NOTIFICATION_CONSUMER_ENABLED'
    value: 'true'
  }
  {
    name: 'NOTIFICATION_SCHEDULER_ENABLED'
    value: 'true'
  }
])

output auditEnvironment array = concat(commonEnvironment, rabbitmqEnvironment, [
  {
    name: 'AUDIT_HTTP_HOST'
    value: '0.0.0.0'
  }
  {
    name: 'AUDIT_HTTP_PORT'
    value: '8082'
  }
  {
    name: 'AUDIT_DB_USER'
    value: 'carebridge_audit_user'
  }
  {
    name: 'AUDIT_DB_PASSWORD'
    secretRef: 'audit-db-password'
  }
  {
    name: 'AUDIT_DB_URL'
    value: 'jdbc:postgresql://${postgresFqdn}:5432/carebridge_audit_db?sslmode=verify-full&sslrootcert=/etc/pki/tls/certs/ca-bundle.crt'
  }
  {
    name: 'OIDC_AUTH_SERVER_URL'
    value: '${keycloakUrl}/realms/carebridge'
  }
  {
    name: 'AUDIT_CONSUMER_ENABLED'
    value: 'true'
  }
  {
    name: 'AUDIT_SCHEDULER_ENABLED'
    value: 'true'
  }
])
