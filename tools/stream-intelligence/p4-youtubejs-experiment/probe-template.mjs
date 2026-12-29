#!/usr/bin/env node
// SPDX-FileCopyrightText: © 2026 Aurelis
// SPDX-License-Identifier: LGPL-3.0-or-later
//
// Isolated laboratory template for evaluating YouTube.js outside the APK (D29).
// Does NOT ship inside Android builds, does NOT bypass DRM/access controls,
// and does NOT send telemetry.

import fs from "node:fs";
import path from "node:path";

function parseArgs(argv) {
  const args = { manifest: null, output: null };
  for (let i = 2; i < argv.length; i++) {
    if (argv[i] === "--manifest" && i + 1 < argv.length) args.manifest = argv[++i];
    else if (argv[i] === "--output" && i + 1 < argv.length) args.output = argv[++i];
  }
  return args;
}

function main() {
  const args = parseArgs(process.argv);
  if (!args.manifest) {
    console.error("Usage: node probe-template.mjs --manifest <tracks.json> [--output <report.json>]");
    process.exitCode = 2;
    return;
  }

  const raw = fs.readFileSync(path.resolve(args.manifest), "utf8");
  const tracks = JSON.parse(raw);
  if (!Array.isArray(tracks)) {
    throw new Error("Manifest must be a JSON array of authorized track descriptors.");
  }

  const report = {
    tool: "p4-youtubejs-experiment",
    mode: "OUT_OF_APK_ISOLATED",
    status: "NOT_EXECUTED_TEMPLATE",
    disclaimer: "No network probe or measurement was fabricated by this template.",
    totalTracks: tracks.length,
    results: tracks.map((track) => ({
      trackId: String(track.id ?? "UNKNOWN"),
      status: "PENDING_LAB_RUN",
      codec: null,
      bitrateKbps: null,
      firstAudioMs: null,
      bytesTransferred: null,
    })),
  };

  const json = JSON.stringify(report, null, 2);
  if (args.output) {
    fs.writeFileSync(path.resolve(args.output), `${json}\n`, "utf8");
  } else {
    process.stdout.write(`${json}\n`);
  }
}

main();
