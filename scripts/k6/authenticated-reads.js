import http from 'k6/http';
import { check } from 'k6';

const base = __ENV.BASE_URL;
const token = __ENV.ACCESS_TOKEN;

if (!base || !token) {
  throw new Error('BASE_URL and ACCESS_TOKEN are required');
}

export const options = {
  discardResponseBodies: true,

  scenarios: {
    authenticated_reads: {
      executor: 'constant-arrival-rate',
      rate: 5,
      timeUnit: '1s',
      duration: '60s',
      preAllocatedVUs: 5,
      maxVUs: 20,
    },
  },

  thresholds: {
    http_req_failed: ['rate<0.01'],
    http_req_duration: ['p(95)<500', 'p(99)<1000'],
    checks: ['rate==1'],
    dropped_iterations: ['count==0'],
  },
};

const params = {
  headers: {
    Authorization: `Bearer ${token}`,
    Accept: 'application/json',
  },
  timeout: '5s',
};

export default function () {
  const patients = http.get(
    `${base}/api/patients`,
    {
      ...params,
      tags: { endpoint: 'patients' },
    }
  );

  check(patients, {
    'patients returns 200': r => r.status === 200,
  });

  const audit = http.get(
    `${base}/api/audit/events?offset=0&limit=10`,
    {
      ...params,
      tags: { endpoint: 'audit' },
    }
  );

  check(audit, {
    'audit returns 200': r => r.status === 200,
  });
}
