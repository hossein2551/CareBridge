param registryName string
param serviceIdentities object

var serviceNames = [
  'api'
  'notification'
  'audit'
  'rabbitmq'
  'keycloak'
  'web'
  'db-bootstrap'
]

var acrPullRoleId = subscriptionResourceId(
  'Microsoft.Authorization/roleDefinitions',
  '7f951dda-4ed3-4680-a7ca-43fe172d538d'
)

resource registry 'Microsoft.ContainerRegistry/registries@2023-07-01' existing = {
  name: registryName
}

resource acrPullAssignments 'Microsoft.Authorization/roleAssignments@2022-04-01' = [
  for service in serviceNames: {
    name: guid(registry.id, serviceIdentities[service].principalId, acrPullRoleId)
    scope: registry
    properties: {
      roleDefinitionId: acrPullRoleId
      principalId: serviceIdentities[service].principalId
      principalType: 'ServicePrincipal'
    }
  }
]

output assignmentCount int = length(serviceNames)
