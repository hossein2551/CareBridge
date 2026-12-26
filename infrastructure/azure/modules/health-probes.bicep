param port int

output probes array = [
  {
    type: 'Startup'
    httpGet: {
      path: '/q/health/started'
      port: port
      scheme: 'HTTP'
    }
    periodSeconds: 10
    timeoutSeconds: 5
    failureThreshold: 30
  }
  {
    type: 'Readiness'
    httpGet: {
      path: '/q/health/ready'
      port: port
      scheme: 'HTTP'
    }
    periodSeconds: 10
    timeoutSeconds: 5
    failureThreshold: 3
  }
  {
    type: 'Liveness'
    httpGet: {
      path: '/q/health/live'
      port: port
      scheme: 'HTTP'
    }
    periodSeconds: 20
    timeoutSeconds: 5
    failureThreshold: 6
  }
]
