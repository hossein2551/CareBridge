param environmentName string
param storageAccountName string
param rabbitmqShareName string

resource environment 'Microsoft.App/managedEnvironments@2025-01-01' existing = {
  name: environmentName
}

resource nfsStorage 'Microsoft.App/managedEnvironments/storages@2025-01-01' = {
  parent: environment
  name: 'rabbitmq-nfs'
  properties: {
    nfsAzureFile: {
      server: '${storageAccountName}.file.core.windows.net'
      shareName: '/${storageAccountName}/${rabbitmqShareName}'
      accessMode: 'ReadWrite'
    }
  }
}

output storageName string = nfsStorage.name
