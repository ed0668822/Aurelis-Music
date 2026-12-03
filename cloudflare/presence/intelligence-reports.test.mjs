import assert from "node:assert/strict";
import { test } from "node:test";
import { aggregateReports, decodeReport, mergeDeviceReports, REPORT_WINDOW_MS } from "./intelligence-reports.mjs";

const windowStart = 32 * REPORT_WINDOW_MS;
const report = (components, fields = {}) => ({
  type: "intelligence-report-v1", windowStart, enabled: true, modelReady: true,
  integrityPassed: 1, components, ...fields,
});

test("rejects identifying fields, unknown components and earlier intervals", () => {
  const now = windowStart + 1000;
  assert.ok(decodeReport(JSON.stringify(report({})), now));
  assert.equal(decodeReport(JSON.stringify(report({}, { accountId: "x" })), now), null);
  assert.equal(decodeReport(JSON.stringify(report({ searchQuery: {} })), now), null);
  assert.equal(decodeReport(JSON.stringify(report({})), now + REPORT_WINDOW_MS), null);
});

test("deduplicates cumulative reports per installation and emits only aggregate counters", () => {
  const initial = report({ inference: { success: 1, fallback: 2, errors: {} } });
  const next = report({ inference: { success: 2, fallback: 2, errors: { io: 1 } } });
  const reports = [
    mergeDeviceReports(mergeDeviceReports(initial, next), initial),
    report({}, { enabled: false, modelReady: false, integrityPassed: 0 }),
  ];
  const aggregate = aggregateReports(windowStart, reports);
  assert.deepEqual(aggregate.devices, { reporting: 2, enabled: 1, used: 1, modelReady: 1 });
  assert.deepEqual(aggregate.integrity, { checked: 1, passed: 1, failed: 0 });
  assert.deepEqual(aggregate.components.inference, {
    attempted: 5, success: 2, fallback: 2, failed: 1, cancelled: 0, errors: { io: 1 },
  });
});
