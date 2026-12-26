param vaultName string
param serviceIdentities object

var permissions = [
  { service: 'api', secret: 'api-db-password' }
  { service: 'api', secret: 'rabbitmq-password' }
  { service: 'notification', secret: 'notification-db-password' }
  { service: 'notification', secret: 'rabbitmq-password' }
  { service: 'audit', secret: 'audit-db-password' }
  { service: 'audit', secret: 'rabbitmq-password' }
  { service: 'rabbitmq', secret: 'rabbitmq-password' }
  { service: 'keycloak', secret: 'keycloak-db-password' }
  { service: 'keycloak', secret: 'keycloak-admin-password' }
  { service: 'db-bootstrap', secret: 'postgres-admin-password' }
  { service: 'db-bootstrap', secret: 'api-db-password' }
  { service: 'db-bootstrap', secret: 'notification-db-password' }
  { service: 'db-bootstrap', secret: 'audit-db-password' }
  { service: 'db-bootstrap', secret: 'keycloak-db-password' }
]

var secretsUserRoleId = subscriptionResourceId(
  'Microsoft.Authorization/roleDefinitions',
  '4633458b-17de-408a-b874-0445c86b69e6'
)

resource vault 'Microsoft.KeyVault/vaults@2023-07-01' existing = {
  name: vaultName
}

resource secrets 'Microsoft.KeyVault/vaults/secrets@2023-07-01' existing = [
  for permission in permissions: {
    parent: vault
    name: permission.secret
  }
]

resource secretAssignments 'Microsoft.Authorization/roleAssignments@2022-04-01' = [
  for (permission, i) in permissions: {
    name: guid(
      secrets[i].id,
      serviceIdentities[permission.service].principalId,
      secretsUserRoleId
    )
    scope: secrets[i]
    properties: {
      roleDefinitionId: secretsUserRoleId
      principalId: serviceIdentities[permission.service].principalId
      principalType: 'ServicePrincipal'
    }
  }
]

output assignmentCount int = length(permissions)
