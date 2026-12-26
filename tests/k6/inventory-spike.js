import http from 'k6/http';
import { check, sleep } from 'k6';
import { Counter, Rate } from 'k6/metrics';

const baseUrl = (__ENV.BASE_URL || 'http://localhost:8085').replace(/\/+$/, '');
const initialStock = Number(__ENV.STOCK || '100');
const spikeVUs = Number(__ENV.SPIKE_VUS || '50');
const oneShot = __ENV.ONE_SHOT === 'true';

if (!Number.isSafeInteger(initialStock) || initialStock < 1) {
  throw new Error('STOCK must be a positive integer');
}

if (!Number.isSafeInteger(spikeVUs) || spikeVUs < 1) {
  throw new Error('SPIKE_VUS must be a positive integer');
}

const baselineVUs = Math.max(1, Math.floor(spikeVUs / 5));
const steadyVUs = Math.max(baselineVUs, Math.floor(spikeVUs / 2));
const reservationSuccesses = new Counter('reservation_successes');
const stockRejections = new Counter('reservation_stock_rejections');
const unexpectedResponses = new Rate('unexpected_response_rate');
const inventoryInvariantFailures = new Counter('inventory_invariant_failures');

http.setResponseCallback(http.expectedStatuses(200, 201, 409));

export const options = {
  scenarios: {
    inventory_spike: oneShot
      ? {
          executor: 'per-vu-iterations',
          vus: spikeVUs,
          iterations: 1,
          maxDuration: '2m',
        }
      : {
          executor: 'ramping-vus',
          startVUs: 0,
          stages: [
            { duration: '10s', target: baselineVUs },
            { duration: '20s', target: steadyVUs },
            { duration: '10s', target: steadyVUs },
            { duration: '5s', target: spikeVUs },
            { duration: '20s', target: spikeVUs },
            { duration: '5s', target: 0 },
          ],
        },
  },
  summaryTrendStats: ['avg', 'min', 'med', 'max', 'p(90)', 'p(95)', 'p(99)'],
  thresholds: {
    checks: ['rate==1'],
    http_req_failed: ['rate==0'],
    unexpected_response_rate: ['rate==0'],
    inventory_invariant_failures: ['count==0'],
  },
};

export function setup() {
  const productId = `k6-${Date.now()}`;
  const response = http.post(
    `${baseUrl}/api/v1/inventory/${productId}/stock`,
    JSON.stringify({ quantity: initialStock }),
    { headers: { 'Content-Type': 'application/json' } },
  );

  if (!check(response, { 'inventory stock setup succeeds': (res) => res.status === 201 })) {
    throw new Error(`Could not seed Inventory stock: HTTP ${response.status}`);
  }

  return { productId };
}

export default function ({ productId }) {
  if (oneShot) {
    sleep(5);
  }

  const response = http.post(
    `${baseUrl}/api/v1/inventory/reservations`,
    JSON.stringify({
      items: [{ productId, quantity: 1 }],
    }),
    {
      headers: {
        'Content-Type': 'application/json',
        'X-User-Id': String(__VU),
      },
      tags: { name: 'inventory_reserve' },
    },
  );

  const expectedStatus = response.status === 201 || response.status === 409;
  unexpectedResponses.add(expectedStatus ? 0 : 1);
  check(response, {
    'reservation succeeded or stock was exhausted': () => expectedStatus,
  });

  if (response.status === 201) {
    reservationSuccesses.add(1);
  } else if (response.status === 409) {
    stockRejections.add(1);
  }
}

export function teardown({ productId }) {
  const response = http.get(`${baseUrl}/api/v1/inventory/${productId}`, {
    tags: { name: 'inventory_final_state' },
  });
  const state = response.status === 200 ? response.json() : {};
  const invariantHolds =
    response.status === 200 &&
    state.quantityOnHand === initialStock &&
    state.reservedQuantity >= 0 &&
    state.availableQuantity >= 0 &&
    state.reservedQuantity + state.availableQuantity === initialStock;

  inventoryInvariantFailures.add(invariantHolds ? 0 : 1);
  check(invariantHolds, {
    'inventory conservation invariant holds after the run': (holds) => holds,
  });
}
