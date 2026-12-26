using '../main.bicep'

param location = 'swedencentral'
param applicationName = 'carebridge'
param environment = 'dev'

param postgresAdministratorPassword = readEnvironmentVariable('AZURE_POSTGRES_ADMIN_PASSWORD')
