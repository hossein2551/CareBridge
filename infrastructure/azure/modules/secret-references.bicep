param vaultUri string
param serviceIdentities object

var permissions = {
  api: [
    'api-db-password'
    'rabbitmq-password'
  ]
  notification: [
    'notification-db-password'
    'rabbitmq-password'
  ]
  audit: [
    'audit-db-password'
    'rabbitmq-password'
  ]
  rabbitmq: [
    'rabbitmq-password'
  ]
  keycloak: [
    'keycloak-db-password'
    'keycloak-admin-password'
  ]
}

var references = toObject(
  items(permissions),
  service => service.key,
  service => map(service.value, secretName => {
    name: secretName
    keyVaultUrl: '${vaultUri}secrets/${secretName}'
    identity: serviceIdentities[service.key].resourceId
  })
)

output apiSecrets array = references.api
output notificationSecrets array = references.notification
output auditSecrets array = references.audit
output rabbitmqSecrets array = references.rabbitmq
output keycloakSecrets array = references.keycloak
