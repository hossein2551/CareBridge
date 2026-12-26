param location string
param resourcePrefix string
param tags object
param containerAppsSubnetId string

resource storage 'Microsoft.Storage/storageAccounts@2023-05-01' = {
  name: '${take(replace(resourcePrefix, '-', ''), 11)}${uniqueString(resourceGroup().id)}'
  location: location
  tags: tags
  kind: 'FileStorage'
  sku: {
    name: 'Premium_LRS'
  }
  properties: {
    supportsHttpsTrafficOnly: false
    minimumTlsVersion: 'TLS1_2'
    allowBlobPublicAccess: false
    allowSharedKeyAccess: false
    publicNetworkAccess: 'Enabled'
    networkAcls: {
      bypass: 'None'
      defaultAction: 'Deny'
      virtualNetworkRules: [
        {
          id: containerAppsSubnetId
          action: 'Allow'
        }
      ]
      ipRules: []
    }
  }
}

resource fileService 'Microsoft.Storage/storageAccounts/fileServices@2023-05-01' = {
  parent: storage
  name: 'default'
}

resource rabbitmqShare 'Microsoft.Storage/storageAccounts/fileServices/shares@2023-05-01' = {
  parent: fileService
  name: 'rabbitmq-data'
  properties: {
    enabledProtocols: 'NFS'
    shareQuota: 100
    rootSquash: 'NoRootSquash'
  }
}

output storageAccountId string = storage.id
output storageAccountName string = storage.name
output rabbitmqShareName string = rabbitmqShare.name
