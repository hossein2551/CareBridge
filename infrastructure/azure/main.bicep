targetScope = 'resourceGroup'

@description('Azure deployment region.')
param location string = 'swedencentral'

@description('Application name.')
param applicationName string = 'carebridge'

@allowed([
  'dev'
  'test'
  'prod'
])
param environment string = 'dev'

var resourcePrefix = '${applicationName}-${environment}'

var tags = {
  application: applicationName
  environment: environment
  managedBy: 'Bicep'
  project: 'CareBridge'
}

output deploymentLocation string = location
output resourcePrefix string = resourcePrefix
output resourceTags object = tags

module monitoring './modules/monitoring.bicep' = {
  name: 'monitoring'
  params: {
    location: location
    resourcePrefix: resourcePrefix
    tags: tags
  }
}

output logAnalyticsWorkspaceId string = monitoring.outputs.workspaceId

module registry './modules/registry.bicep' = {
  name: 'registry'
  params: {
    location: location
    resourcePrefix: resourcePrefix
    tags: tags
  }
}

output containerRegistryId string = registry.outputs.registryId
output containerRegistryName string = registry.outputs.registryName
output containerRegistryLoginServer string = registry.outputs.loginServer

module serviceIdentities './modules/service-identities.bicep' = {
  name: 'service-identities'
  params: {
    location: location
    resourcePrefix: resourcePrefix
    tags: tags
  }
}

output serviceIdentityDetails object = serviceIdentities.outputs.serviceIdentities


module keyvault './modules/keyvault.bicep' = if (!restrictKeyVaultNetwork) {
  name: 'keyvault'
  params: {
    location: location
    resourcePrefix: resourcePrefix
    tags: tags
  }
}

module restrictedKeyvault './modules/keyvault-restricted.bicep' = if (restrictKeyVaultNetwork) {
  name: 'keyvault'
  params: {
    containerAppsSubnetId: network.outputs.containerAppsSubnetId
    administratorIpRules: keyVaultAdministratorIpRules
    location: location
    resourcePrefix: resourcePrefix
    tags: tags
  }
}

output keyVaultId string = (restrictKeyVaultNetwork ? restrictedKeyvault!.outputs.vaultId : keyvault!.outputs.vaultId)
output keyVaultName string = (restrictKeyVaultNetwork ? restrictedKeyvault!.outputs.vaultName : keyvault!.outputs.vaultName)
output keyVaultUri string = (restrictKeyVaultNetwork ? restrictedKeyvault!.outputs.vaultUri : keyvault!.outputs.vaultUri)

@secure()
param postgresAdministratorPassword string

module postgresql './modules/postgresql.bicep' = {
  name: 'postgresql'
  params: {
    location: location
    resourcePrefix: resourcePrefix
    tags: tags
    administratorPassword: postgresAdministratorPassword
    delegatedSubnetId: network.outputs.postgresqlSubnetId
    privateDnsZoneId: privateDns.outputs.privateDnsZoneId
  }
}

output postgresServerId string = postgresql.outputs.serverId
output postgresServerName string = postgresql.outputs.serverName
output postgresServerFqdn string = postgresql.outputs.serverFqdn

module storage './modules/storage.bicep' = {
  name: 'storage'
  params: {
    location: location
    resourcePrefix: resourcePrefix
    tags: tags
  }
}

output storageAccountId string = storage.outputs.storageAccountId
output storageAccountName string = storage.outputs.storageAccountName
output rabbitmqShareName string = storage.outputs.rabbitmqShareName

module network './modules/network.bicep' = {
  name: 'network'
  params: {
    location: location
    resourcePrefix: resourcePrefix
    tags: tags
  }
}

output virtualNetworkId string = network.outputs.virtualNetworkId
output containerAppsSubnetId string = network.outputs.containerAppsSubnetId
output postgresqlSubnetId string = network.outputs.postgresqlSubnetId

module privateDns './modules/private-dns.bicep' = {
  name: 'private-dns'
  params: {
    resourcePrefix: resourcePrefix
    virtualNetworkId: network.outputs.virtualNetworkId
    tags: tags
  }
}


module containerEnvironment './modules/container-environment.bicep' = {
  name: 'container-environment'
  params: {
    location: location
    resourcePrefix: resourcePrefix
    tags: tags
    infrastructureSubnetId: network.outputs.containerAppsSubnetId
    workspaceId: monitoring.outputs.workspaceId
  }
}

output containerEnvironmentId string = containerEnvironment.outputs.environmentId
output containerEnvironmentName string = containerEnvironment.outputs.environmentName
output containerEnvironmentDomain string = containerEnvironment.outputs.defaultDomain

module serviceAcrRbac './modules/service-acr-rbac.bicep' = {
  name: 'service-acr-rbac'
  params: {
    registryName: registry.outputs.registryName
    serviceIdentities: serviceIdentities.outputs.serviceIdentities
  }
}

module serviceKeyVaultRbac './modules/service-keyvault-rbac.bicep' = if (deployBootstrap) {
  name: 'service-keyvault-rbac'
  params: {
    vaultName: restrictKeyVaultNetwork ? restrictedKeyvault!.outputs.vaultName : keyvault!.outputs.vaultName
    serviceIdentities: serviceIdentities.outputs.serviceIdentities
  }
}

module environmentStorage './modules/environment-storage.bicep' = {
  name: 'environment-storage'
  params: {
    environmentName: containerEnvironment.outputs.environmentName
    storageAccountName: storage.outputs.storageAccountName
    fileShareName: storage.outputs.rabbitmqShareName
  }
}

output environmentStorageName string = environmentStorage.outputs.storageName

module secretReferences './modules/secret-references.bicep' = {
  name: 'secret-references'
  params: {
    vaultUri: (restrictKeyVaultNetwork ? restrictedKeyvault!.outputs.vaultUri : keyvault!.outputs.vaultUri)
    serviceIdentities: serviceIdentities.outputs.serviceIdentities
  }
}


@allowed([
  'infrastructure'
  'bootstrap'
  'applications'
])
param deploymentPhase string = 'infrastructure'

param imageTag string = 'azure-dev'

var deployBootstrap = deploymentPhase != 'infrastructure'
var deployApplications = deploymentPhase == 'applications'

module databaseBootstrap './modules/database-bootstrap-job.bicep' = if (deployBootstrap) {
  name: 'database-bootstrap-job'
  params: {
    location: location
    jobName: '${resourcePrefix}-db-bootstrap'
    tags: tags
    environmentId: containerEnvironment.outputs.environmentId
    identityId: serviceIdentities.outputs.serviceIdentities['db-bootstrap'].resourceId
    registryServer: registry.outputs.loginServer
    image: '${registry.outputs.loginServer}/carebridge-db-bootstrap:${imageTag}'
    postgresFqdn: postgresql.outputs.serverFqdn
    vaultUri: (restrictKeyVaultNetwork ? restrictedKeyvault!.outputs.vaultUri : keyvault!.outputs.vaultUri)
  }
  dependsOn: [
    serviceAcrRbac
    serviceKeyVaultRbac
  ]
}

output deploymentPhase string = deploymentPhase
output databaseBootstrapJobName string = deployBootstrap ? databaseBootstrap!.outputs.jobName : ''
var rabbitmqAppName = '${resourcePrefix}-rabbitmq'
var keycloakAppName = '${resourcePrefix}-keycloak'
var apiAppName = '${resourcePrefix}-api'
var notificationAppName = '${resourcePrefix}-notification'
var auditAppName = '${resourcePrefix}-audit'
var webAppName = '${resourcePrefix}-web'

var keycloakUrl = 'https://${keycloakAppName}.${containerEnvironment.outputs.defaultDomain}'
var webOrigin = 'https://${webAppName}.${containerEnvironment.outputs.defaultDomain}'

module backendEnvironment './modules/backend-environment.bicep' = if (deployApplications) {
  name: 'backend-environment'
  params: {
    postgresFqdn: postgresql.outputs.serverFqdn
    rabbitmqHost: rabbitmqAppName
    keycloakUrl: keycloakUrl
    webOrigin: webOrigin
  }
}

module rabbitmqEnvironment './modules/rabbitmq-environment.bicep' = if (deployApplications) {
  name: 'rabbitmq-environment'
}

module keycloakEnvironment './modules/keycloak-environment.bicep' = if (deployApplications) {
  name: 'keycloak-environment'
  params: {
    postgresFqdn: postgresql.outputs.serverFqdn
    keycloakUrl: keycloakUrl
  }
}

module rabbitmqApp './modules/container-app.bicep' = if (deployApplications) {
  name: 'rabbitmq-app'
  params: {
    location: location
    appName: rabbitmqAppName
    tags: tags
    environmentId: containerEnvironment.outputs.environmentId
    identityId: serviceIdentities.outputs.serviceIdentities.rabbitmq.resourceId
    registryServer: registry.outputs.loginServer
    image: '${registry.outputs.loginServer}/carebridge-rabbitmq-azure:${imageTag}'
    cpu: '0.5'
    memory: '1Gi'
    targetPort: 5672
    transport: 'tcp'
    environmentVariables: rabbitmqEnvironment!.outputs.environmentVariables
    probes: rabbitmqEnvironment!.outputs.probes
    secretConfiguration: {
      items: secretReferences.outputs.rabbitmqSecrets
    }
    volumes: [
      {
        name: 'rabbitmq-data'
        storageType: 'AzureFile'
        storageName: environmentStorage.outputs.storageName
      }
    ]
    volumeMounts: rabbitmqEnvironment!.outputs.volumeMounts
  }
  dependsOn: [
    serviceAcrRbac
    serviceKeyVaultRbac
  ]
}

module keycloakApp './modules/container-app.bicep' = if (deployApplications) {
  name: 'keycloak-app'
  params: {
    location: location
    appName: keycloakAppName
    tags: tags
    environmentId: containerEnvironment.outputs.environmentId
    identityId: serviceIdentities.outputs.serviceIdentities.keycloak.resourceId
    registryServer: registry.outputs.loginServer
    image: '${registry.outputs.loginServer}/carebridge-keycloak-azure:${imageTag}'
    cpu: '0.5'
    memory: '1Gi'
    targetPort: 8080
    externalIngress: true
    environmentVariables: keycloakEnvironment!.outputs.environmentVariables
    containerArgs: keycloakEnvironment!.outputs.startupArguments
    secretConfiguration: {
      items: secretReferences.outputs.keycloakSecrets
    }
    probes: [
      {
        type: 'Startup'
        httpGet: {
          port: 9000
          path: '/health/started'
        }
        periodSeconds: 10
        timeoutSeconds: 5
        failureThreshold: 30
      }
      {
        type: 'Readiness'
        httpGet: {
          port: 9000
          path: '/health/ready'
        }
        periodSeconds: 10
        timeoutSeconds: 5
        failureThreshold: 3
      }
      {
        type: 'Liveness'
        httpGet: {
          port: 9000
          path: '/health/live'
        }
        periodSeconds: 20
        timeoutSeconds: 5
        failureThreshold: 6
      }
    ]
  }
  dependsOn: [
    serviceAcrRbac
    serviceKeyVaultRbac
  ]
}

var backendServices = [
  {
    name: apiAppName
    imageName: 'carebridge-api'
    port: 8080
    ingressEnabled: true
  }
  {
    name: notificationAppName
    imageName: 'carebridge-notification-service'
    port: 8081
    ingressEnabled: false
  }
  {
    name: auditAppName
    imageName: 'carebridge-audit-service'
    port: 8082
    ingressEnabled: true
  }
]

module backendProbes './modules/health-probes.bicep' = [for (service, i) in backendServices: if (deployApplications) {
  name: 'backend-probes-${i}'
  params: {
    port: service.port
  }
}]

module backendApps './modules/container-app.bicep' = [for (service, i) in backendServices: if (deployApplications) {
  name: 'backend-app-${i}'
  params: {
    location: location
    appName: service.name
    tags: tags
    environmentId: containerEnvironment.outputs.environmentId
    identityId: serviceIdentities.outputs.serviceIdentities[['api', 'notification', 'audit'][i]].resourceId
    registryServer: registry.outputs.loginServer
    image: '${registry.outputs.loginServer}/${service.imageName}:${imageTag}'
    targetPort: service.port
    ingressEnabled: service.ingressEnabled
    externalIngress: false
    environmentVariables: i == 0 ? backendEnvironment!.outputs.apiEnvironment : i == 1 ? backendEnvironment!.outputs.notificationEnvironment : backendEnvironment!.outputs.auditEnvironment
    probes: backendProbes[i]!.outputs.probes
    secretConfiguration: {
      items: i == 0 ? secretReferences.outputs.apiSecrets : i == 1 ? secretReferences.outputs.notificationSecrets : secretReferences.outputs.auditSecrets
    }
  }
  dependsOn: [
    rabbitmqApp
    keycloakApp
    serviceAcrRbac
    serviceKeyVaultRbac
  ]
}]

output azureKeycloakUrl string = deployApplications ? keycloakUrl : ''
output azureWebOrigin string = deployApplications ? webOrigin : ''

module webApp './modules/container-app.bicep' = if (deployApplications) {
  name: 'web-app'
  params: {
    location: location
    appName: webAppName
    tags: tags
    environmentId: containerEnvironment.outputs.environmentId
    identityId: serviceIdentities.outputs.serviceIdentities.web.resourceId
    registryServer: registry.outputs.loginServer
    image: '${registry.outputs.loginServer}/carebridge-web-azure:${imageTag}'
    cpu: '0.25'
    memory: '0.5Gi'
    targetPort: 8080
    externalIngress: true
    transport: 'http'
    environmentVariables: [
      {
        name: 'CORE_BACKEND_URL'
        value: 'https://${backendApps[0]!.outputs.fqdn}'
      }
      {
        name: 'AUDIT_BACKEND_URL'
        value: 'https://${backendApps[2]!.outputs.fqdn}'
      }
    ]
    probes: [
      {
        type: 'Startup'
        httpGet: {
          port: 8080
          path: '/gateway/health'
        }
        periodSeconds: 10
        timeoutSeconds: 5
        failureThreshold: 30
      }
      {
        type: 'Readiness'
        httpGet: {
          port: 8080
          path: '/gateway/health'
        }
        periodSeconds: 10
        timeoutSeconds: 5
        failureThreshold: 3
      }
      {
        type: 'Liveness'
        httpGet: {
          port: 8080
          path: '/gateway/health'
        }
        periodSeconds: 20
        timeoutSeconds: 5
        failureThreshold: 6
      }
    ]
  }
  dependsOn: [
    keycloakApp
    serviceAcrRbac
    serviceKeyVaultRbac
  ]
}

output webApplicationId string = deployApplications ? webApp!.outputs.containerAppId : ''
output webApplicationUrl string = deployApplications ? 'https://${webApp!.outputs.fqdn}' : ''


param restrictKeyVaultNetwork bool = false
param keyVaultAdministratorIpRules array = []
