param postgresFqdn string
param keycloakUrl string

output environmentVariables array = [
  {
    name: 'KC_DB'
    value: 'postgres'
  }
  {
    name: 'KC_DB_URL'
    value: 'jdbc:postgresql://${postgresFqdn}:5432/keycloak_db?sslmode=verify-full&sslrootcert=/etc/pki/tls/certs/ca-bundle.crt'
  }
  {
    name: 'KC_DB_USERNAME'
    value: 'carebridge_keycloak_user'
  }
  {
    name: 'KC_DB_PASSWORD'
    secretRef: 'keycloak-db-password'
  }
  {
    name: 'KC_BOOTSTRAP_ADMIN_USERNAME'
    value: 'admin'
  }
  {
    name: 'KC_BOOTSTRAP_ADMIN_PASSWORD'
    secretRef: 'keycloak-admin-password'
  }
  {
    name: 'KC_HOSTNAME'
    value: keycloakUrl
  }
  {
    name: 'KC_HOSTNAME_STRICT'
    value: 'true'
  }
  {
    name: 'KC_HTTP_ENABLED'
    value: 'true'
  }
  {
    name: 'KC_PROXY_HEADERS'
    value: 'xforwarded'
  }
  {
    name: 'KC_HEALTH_ENABLED'
    value: 'true'
  }
  {
    name: 'KC_DB_POOL_INITIAL_SIZE'
    value: '2'
  }
  {
    name: 'KC_DB_POOL_MIN_SIZE'
    value: '2'
  }
  {
    name: 'KC_DB_POOL_MAX_SIZE'
    value: '5'
  }
  {
    name: 'JAVA_OPTS_KC_HEAP'
    value: '-Xms128m -Xmx512m'
  }
]

output startupArguments array = [
  'start'
  '--import-realm'
]
