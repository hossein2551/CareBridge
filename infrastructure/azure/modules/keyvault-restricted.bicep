param containerAppsSubnetId string
param administratorIpRules array = []

param location string
param resourcePrefix string
param tags object

var vaultName = '${take(replace(resourcePrefix, '-', ''), 11)}${uniqueString(resourceGroup().id)}'

resource vault 'Microsoft.KeyVault/vaults@2023-07-01' = {
  name: vaultName
  location: location
  tags: tags
  properties: {
    tenantId: tenant().tenantId
    sku: {
      family: 'A'
      name: 'standard'
    }
    enableRbacAuthorization: true
    enableSoftDelete: true
    softDeleteRetentionInDays: 7
    enablePurgeProtection: false
    publicNetworkAccess: 'Enabled'
    accessPolicies: []
    networkAcls: {
      bypass: 'None'
      defaultAction: 'Deny'
      ipRules: [
        for ip in administratorIpRules: {
          value: ip
        }
      ]
      virtualNetworkRules: [
        {
          id: containerAppsSubnetId
          ignoreMissingVnetServiceEndpoint: false
        }
      ]
    }
  }
}

output vaultId string = vault.id
output vaultName string = vault.name
output vaultUri string = vault.properties.vaultUri
