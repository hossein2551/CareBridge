output environmentVariables array = [
  {
    name: 'RABBITMQ_DEFAULT_USER'
    value: 'carebridge'
  }
  {
    name: 'RABBITMQ_DEFAULT_PASS'
    secretRef: 'rabbitmq-password'
  }
  {
    name: 'RABBITMQ_NODENAME'
    value: 'rabbit@localhost'
  }
  {
    name: 'RABBITMQ_SERVER_ADDITIONAL_ERL_ARGS'
    value: '+S 2:2'
  }
]

output probes array = [
  {
    type: 'Startup'
    tcpSocket: {
      port: 5672
    }
    periodSeconds: 10
    timeoutSeconds: 5
    failureThreshold: 30
  }
  {
    type: 'Readiness'
    tcpSocket: {
      port: 5672
    }
    periodSeconds: 10
    timeoutSeconds: 5
    failureThreshold: 3
  }
  {
    type: 'Liveness'
    tcpSocket: {
      port: 5672
    }
    periodSeconds: 20
    timeoutSeconds: 5
    failureThreshold: 6
  }
]

output volumeMounts array = [
  {
    volumeName: 'rabbitmq-data'
    mountPath: '/var/lib/rabbitmq'
  }
]
