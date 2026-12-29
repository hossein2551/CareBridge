param location string
param resourcePrefix string
param tags object

var storageName = '${take(replace(resourcePrefix, '-', ''), 11)}${uniqueString(resourceGroup().id)}'

resource storage 'Microsoft.Storage/storageAccounts@2023-05-01' = {
  name: storageName
  location: location
  tags: tags
  kind: 'StorageV2'
  sku: {
    name: 'Standard_LRS'
  }
  properties: {
    supportsHttpsTrafficOnly: true
    minimumTlsVersion: 'TLS1_2'
    allowBlobPublicAccess: false
    allowSharedKeyAccess: true
    publicNetworkAccess: 'Enabled'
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
    shareQuota: 5
    enabledProtocols: 'SMB'
  }
}

output storageAccountId string = storage.id
output storageAccountName string = storage.name
output rabbitmqShareName string = rabbitmqShare.name
