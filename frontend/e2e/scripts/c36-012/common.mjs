import {appendFileSync, readFileSync, writeFileSync} from 'node:fs';
import {resolve} from 'node:path';
import {pathToFileURL} from 'node:url';
export function need(ok, message) { if (!ok) throw new Error(message); }
export const today = () => new Intl.DateTimeFormat('sv-SE', {timeZone:'Asia/Seoul'}).format(new Date());
export const addDay = d => new Date(Date.parse(d+'T12:00:00Z')+86400000).toISOString().slice(0,10);
export async function run(feature, fn) {
  const log=resolve(process.env.PREP_LOG || `${feature}.run.jsonl`);
  const stateFile=resolve(process.env.PREP_PROGRESS || `${feature}.progress.json`);
  const event = value => appendFileSync(log, JSON.stringify({at:new Date().toISOString(),feature,runId:process.env.RUN_ID,...value})+'\n', {mode:0o600});
  try {
    need(process.env.RUN_ID, 'RUN_ID(실행 번호)가 필요합니다.');
    need(process.env.PREP_TRANSPORT, 'PREP_TRANSPORT=1번이 제공하는 인증 전송 모듈의 절대 경로. 로그인 파일을 이 스크립트가 직접 읽지 않습니다.');
    const module=await import(pathToFileURL(resolve(process.env.PREP_TRANSPORT)).href);
    // 전송 모듈은 request(role, method, path, body) => {status, body} 계약.
    // URL은 이곳에서 고정하므로 다른 서버 호출은 허용하지 않는다.
    const request=async(role,method,path,body) => {
      need(path.startsWith('/api/') && !path.includes('://'), '정식 API 경로만 허용');
      const r=await module.request(role,method,'http://127.0.0.1:8401'+path,body);
      event({role,method,path,status:r.status}); // 인증·본문·코드는 기록하지 않는다.
      need(r.status>=200 && r.status<300, `${method} ${path}: HTTP ${r.status} (본문은 인증 전송 담당이 확인)`);
      return r.body;
    };
    const save=s=>writeFileSync(stateFile,JSON.stringify(s,null,2)+'\n',{mode:0o600});
    const load=()=>JSON.parse(readFileSync(stateFile,'utf8'));
    event({phase:'START'});
    await fn({request,save,load,event,mode:process.argv[2] || 'check'});
    event({phase:'DONE'});
  } catch(e) { event({phase:'BLOCKED',message:e.message}); console.error(e.message); process.exitCode=1; }
}
