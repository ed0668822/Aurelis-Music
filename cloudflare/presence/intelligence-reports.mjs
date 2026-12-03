// SPDX-FileCopyrightText: © 2026 Aurelis
// SPDX-License-Identifier: LGPL-3.0-or-later

export const INTELLIGENCE_REPORT = "intelligence-report-v1";
export const REPORT_WINDOW_MS = 900_000;
export const REPORT_OBJECT_PREFIX = "aurelis-intelligence-v1:";
export const REPORT_COMPONENTS = [
  "inference", "automix", "autoplay", "recommendations", "lyrics", "learning", "model_load",
];
const ERROR_CODES = ["io", "inference_failed", "unsupported"];
const MAX_EVENTS = 10_000;
const object = value => value !== null && typeof value === "object" && !Array.isArray(value);
const only = (value, keys) => object(value) && Object.keys(value).every(key => keys.includes(key));
const count = value => Number.isSafeInteger(value) && value >= 0 && value <= MAX_EVENTS;

export function decodeReport(message, now) {
  if (typeof message !== "string" || message.length > 2048) return null;
  let value;
  try { value = JSON.parse(message); } catch { return null; }
  if (!only(value, ["type", "windowStart", "enabled", "modelReady", "integrityPassed", "components"]) ||
      value.type !== INTELLIGENCE_REPORT ||
      value.windowStart !== now - now % REPORT_WINDOW_MS ||
      typeof value.enabled !== "boolean" || typeof value.modelReady !== "boolean" ||
      ![0, 1].includes(value.integrityPassed) || !only(value.components, REPORT_COMPONENTS) ||
      (!value.enabled && (value.modelReady || value.integrityPassed || Object.keys(value.components).length))
  ) return null;

  for (const component of Object.values(value.components)) {
    if (!only(component, ["success", "fallback", "errors"]) ||
        !count(component.success) || !count(component.fallback) || !only(component.errors, ERROR_CODES) ||
        !Object.values(component.errors).every(count) ||
        component.success + component.fallback + sumErrors(component.errors) > MAX_EVENTS
    ) return null;
  }
  return value;
}

const sumErrors = errors => Object.values(errors).reduce((sum, value) => sum + value, 0);

export function mergeDeviceReports(previous, incoming) {
  if (!previous) return incoming;
  const components = { ...previous.components };
  for (const [name, current] of Object.entries(incoming.components)) {
    const before = components[name];
    const errors = { ...before?.errors };
    for (const [code, value] of Object.entries(current.errors)) {
      errors[code] = Math.max(errors[code] ?? 0, value);
    }
    components[name] = {
      errors,
      success: Math.max(before?.success ?? 0, current.success),
      fallback: Math.max(before?.fallback ?? 0, current.fallback),
    };
  }
  return {
    ...incoming,
    enabled: previous.enabled || incoming.enabled,
    modelReady: previous.modelReady || incoming.modelReady,
    integrityPassed: Math.max(previous.integrityPassed, incoming.integrityPassed),
    components,
  };
}

export function aggregateReports(windowStart, reports) {
  const devices = { reporting: 0, enabled: 0, used: 0, modelReady: 0 };
  const integrity = { checked: 0, passed: 0, failed: 0 };
  const components = {};
  for (const report of reports) {
    devices.reporting += 1;
    devices.enabled += Number(report.enabled);
    devices.modelReady += Number(report.modelReady);
    integrity.checked += report.integrityPassed;
    integrity.passed += report.integrityPassed;
    let used = false;
    for (const [name, current] of Object.entries(report.components)) {
      const component = components[name] ??= {
        attempted: 0, success: 0, failed: 0, fallback: 0, cancelled: 0, errors: {},
      };
      const failed = sumErrors(current.errors);
      component.success += current.success;
      component.fallback += current.fallback;
      component.failed += failed;
      component.attempted += current.success + failed + current.fallback;
      for (const [code, value] of Object.entries(current.errors)) {
        component.errors[code] = (component.errors[code] ?? 0) + value;
      }
      if (name !== "model_load" && current.success > 0) used = true;
    }
    devices.used += Number(used);
  }
  return {
    schemaVersion: 1,
    windowStart,
    windowEnd: windowStart + REPORT_WINDOW_MS,
    devices,
    integrity,
    components,
  };
}
