import { openSync, writeSync, ftruncateSync, fsyncSync, closeSync } from 'node:fs';
import { resolve } from 'node:path';
import { pathToFileURL } from 'node:url';
import { prepare } from './fixtures.mjs';
const env = process.env;
let fd;
try {
  if (process.argv.length !== 2 || !env.RUN_ID || env.C36_TARGET_DB !== 'shop_full' || !env.C36_OUTPUT || !env.PREP_TRANSPORT)
    throw new Error('인자 없음. RUN_ID/C36_TARGET_DB=shop_full/C36_OUTPUT/PREP_TRANSPORT 필요');
  const plan = JSON.parse(env.C36_033_PLAN || '{}');
  const origin = new URL(env.BACKEND_URL || 'http://127.0.0.1:8401');
  if (origin.username || origin.password || origin.search || origin.hash || origin.pathname !== '/') throw new Error('BACKEND_URL은 인증 없는 원점만 허용');
  const transport = await import(pathToFileURL(resolve(env.PREP_TRANSPORT)).href);
  fd = openSync(env.C36_OUTPUT, 'wx', 0o600);
  const journal = { task: 'C36-033', runId: env.RUN_ID, startedAt: new Date().toISOString(), origin: origin.origin,
    status: 'running', fixtures: {}, changes: [] };
  const save = () => {
    const data = Buffer.from(JSON.stringify(journal, null, 2));
    ftruncateSync(fd, 0);
    let offset = 0;
    while (offset < data.length) offset += writeSync(fd, data, offset, data.length - offset, offset);
    fsyncSync(fd);
  };
  save();
  const q = async (role, method, path, body) => {
    let r;
    try { r = await transport.request(role, method, origin.origin + path, body); }
    catch { throw new Error(`${method} ${path}: 전송 실패; pending 원장을 확인하세요`); }
    if (!(r.status >= 200 && r.status < 300)) throw new Error(`${method} ${path}: HTTP ${r.status}`);
    return r.body;
  };
  await prepare({ q, plan, env, journal, save });
  process.exitCode = journal.status === 'prepared' ? 0 : 2;
} catch (e) { console.error(e instanceof SyntaxError ? 'C36_033_PLAN JSON 형식 오류' : e.message); process.exitCode = 1; }
finally { if (fd !== undefined) closeSync(fd); }
