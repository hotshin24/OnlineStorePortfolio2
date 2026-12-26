#!/usr/bin/env node
// One read-only plan for both suites. Keep the final release gate on --final.
import { spawnSync } from 'node:child_process';
import { fileURLToPath } from 'node:url';
const planner = fileURLToPath(new URL('../backend/src/test/scripts/affected_tests.py', import.meta.url));
const result = spawnSync('python3', [planner, ...process.argv.slice(2)], { stdio: 'inherit' });
if (result.error) { console.error(result.error.message); process.exit(1); }
process.exit(result.status ?? 1);
