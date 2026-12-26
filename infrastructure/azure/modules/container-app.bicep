param containerCommand array = []
param containerArgs array = []
param ingressEnabled bool = true

param location string
param appName string
param tags object
param environmentId string
param identityId string
param registryServer string = ''
param image string

@allowed([
  '0.25'
  '0.5'
  '1.0'
])
param cpu string = '0.25'

param memory string = '0.5Gi'
param targetPort int
param externalIngress bool = false

@allowed([
  'auto'
  'http'
  'http2'
  'tcp'
])
param transport string = 'auto'

param exposedPort int = targetPort

param minReplicas int = 1
param maxReplicas int = 1

param environmentVariables array = []
param probes array = []
param volumes array = []
param volumeMounts array = []

@secure()
param secretConfiguration object = {}

resource app 'Microsoft.App/containerApps@2024-03-01' = {
  name: appName
  location: location
  tags: tags
  identity: {
    type: 'UserAssigned'
    userAssignedIdentities: {
      '${identityId}': {}
    }
  }
  properties: {
    managedEnvironmentId: environmentId
    workloadProfileName: 'Consumption'
    configuration: {
      activeRevisionsMode: 'Single'
      ingress: ingressEnabled ? union({
        external: externalIngress
        targetPort: targetPort
        transport: transport
        allowInsecure: false
      }, transport == 'tcp' ? { exposedPort: exposedPort } : {}) : null
      registries: empty(registryServer) ? [] : [
        {
          server: registryServer
          identity: identityId
        }
      ]
      secrets: secretConfiguration.?items ?? []
    }
    template: {
      volumes: volumes
      containers: [
        {
          name: appName
          image: image
          command: empty(containerCommand) ? null : containerCommand
          args: empty(containerArgs) ? null : containerArgs
          env: environmentVariables
          probes: probes
          volumeMounts: volumeMounts
          resources: {
            cpu: json(cpu)
            memory: memory
          }
        }
      ]
      scale: {
        minReplicas: minReplicas
        maxReplicas: maxReplicas
      }
    }
  }
}

output containerAppId string = app.id
output containerAppName string = app.name
output fqdn string = ingressEnabled ? app.properties.configuration.ingress.fqdn : ''
