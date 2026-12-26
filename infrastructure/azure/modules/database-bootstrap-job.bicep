param location string
param jobName string
param tags object
param environmentId string
param identityId string
param registryServer string
param image string
param postgresFqdn string
param postgresAdministrator string = 'carebridgeadmin'
param vaultUri string

var passwordMappings = [
  {
    name: 'postgres-admin-password'
    environmentName: 'PGPASSWORD'
  }
  {
    name: 'api-db-password'
    environmentName: 'API_DB_PASSWORD'
  }
  {
    name: 'notification-db-password'
    environmentName: 'NOTIFICATION_DB_PASSWORD'
  }
  {
    name: 'audit-db-password'
    environmentName: 'AUDIT_DB_PASSWORD'
  }
  {
    name: 'keycloak-db-password'
    environmentName: 'KEYCLOAK_DB_PASSWORD'
  }
]

resource bootstrapJob 'Microsoft.App/jobs@2024-03-01' = {
  name: jobName
  location: location
  tags: tags
  identity: {
    type: 'UserAssigned'
    userAssignedIdentities: {
      '${identityId}': {}
    }
  }
  properties: {
    environmentId: environmentId
    workloadProfileName: 'Consumption'
    configuration: {
      triggerType: 'Manual'
      replicaTimeout: 600
      replicaRetryLimit: 0
      manualTriggerConfig: {
        parallelism: 1
        replicaCompletionCount: 1
      }
      registries: [
        {
          server: registryServer
          identity: identityId
        }
      ]
      secrets: [
        for mapping in passwordMappings: {
          name: mapping.name
          keyVaultUrl: '${vaultUri}secrets/${mapping.name}'
          identity: identityId
        }
      ]
    }
    template: {
      containers: [
        {
          name: 'database-bootstrap'
          image: image
          resources: {
            cpu: json('0.25')
            memory: '0.5Gi'
          }
          env: concat([
            {
              name: 'PGHOST'
              value: postgresFqdn
            }
            {
              name: 'PGUSER'
              value: postgresAdministrator
            }
          ], map(passwordMappings, mapping => {
              name: mapping.environmentName
              secretRef: mapping.name
            }))
        }
      ]
    }
  }
}

output jobId string = bootstrapJob.id
output jobName string = bootstrapJob.name
