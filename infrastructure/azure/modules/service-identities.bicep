param location string
param resourcePrefix string
param tags object

var serviceNames = [
  'api'
  'notification'
  'audit'
  'rabbitmq'
  'keycloak'
  'web'
  'db-bootstrap'
]

resource identities 'Microsoft.ManagedIdentity/userAssignedIdentities@2023-01-31' = [
  for service in serviceNames: {
    name: '${resourcePrefix}-${service}-identity'
    location: location
    tags: tags
  }
]

output serviceIdentities object = {
  'api': {
    resourceId: identities[0].id
    principalId: identities[0].properties.principalId
    clientId: identities[0].properties.clientId
  }
  'notification': {
    resourceId: identities[1].id
    principalId: identities[1].properties.principalId
    clientId: identities[1].properties.clientId
  }
  'audit': {
    resourceId: identities[2].id
    principalId: identities[2].properties.principalId
    clientId: identities[2].properties.clientId
  }
  'rabbitmq': {
    resourceId: identities[3].id
    principalId: identities[3].properties.principalId
    clientId: identities[3].properties.clientId
  }
  'keycloak': {
    resourceId: identities[4].id
    principalId: identities[4].properties.principalId
    clientId: identities[4].properties.clientId
  }
  'web': {
    resourceId: identities[5].id
    principalId: identities[5].properties.principalId
    clientId: identities[5].properties.clientId
  }
  'db-bootstrap': {
    resourceId: identities[6].id
    principalId: identities[6].properties.principalId
    clientId: identities[6].properties.clientId
  }
}
