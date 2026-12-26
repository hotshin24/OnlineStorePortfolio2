import {createServer} from 'vite';
import React from 'react';
import {renderToStaticMarkup} from 'react-dom/server';
import assert from 'node:assert/strict';
import { fileURLToPath } from 'node:url';
const root=fileURLToPath(new URL('..',import.meta.url));
const server=await createServer({root,server:{middlewareMode:true,ws:false,hmr:false},appType:'custom'});
try {
const render=async(name,props)=>{const m=await server.ssrLoadModule(`/src/components/ui/${name}.tsx`);const html=renderToStaticMarkup(React.createElement(m[name],props));assert(!/NaN|Infinity/.test(html),name);assert(html.includes('표로 보기'),name);return html;};
const w=await render('WaterfallChart',{label:'검사',steps:[{key:'a',name:'시작',value:100,total:true},{key:'b',name:'차감',value:-30},{key:'c',name:'합계',value:70,total:true}],format:String});assert(w.includes('누계 70'));
for(const name of ['HeatMap','CompareArea','StackedColumns']) {const base={label:'검사',cells:[],points:[],periods:[],series:[]};await render(name,base);}
const heat=await render('HeatMap',{label:'시간',cells:[{day:0,hour:0,value:0}]});assert.equal((heat.match(/<button/g)||[]).length,168);assert(heat.includes('0시: 0'));assert(heat.includes('자료 없음'));
await render('HalfGauge',{label:'목표',value:0,target:70});await render('HalfGauge',{label:'목표',value:null});
const flow=await render('StageFlow',{label:'흐름',stages:[],onSelect:()=>{}});assert.equal((flow.match(/<button/g)||[]).length,6);
await render('CompareArea',{label:'비교',points:[{label:'1일',value:0,previous:null},{label:'2일',value:-5,previous:3}]});
await render('StackedColumns',{label:'누적',series:[{key:'a',label:'A'},{key:'b',label:'B'}],periods:[{label:'오늘',values:{a:-3,b:0}}]});
const donut=await render('DonutChart',{title:'합계',parts:[{label:'영',value:0}],format:String});assert(donut.includes('합계 0'));
await render('ColorKpi',{label:'지표',items:[{key:'a',name:'영',value:0,color:'blue',trend:[null,0,-1],change:0,comparisonLabel:'전일'}]});
await render('Treemap',{label:'분포',items:[],format:String});
for (const name of ['LineChart', 'CompareChart']) {
  const module = await server.ssrLoadModule(`/src/components/ui/${name}.tsx`);
  const props = name === 'LineChart' ? { labels:['12/01','12/02'], series:[{name:'실제',values:[null,0]}] } : { name:'실제',prevName:'앞 기간',points:[{label:'12/01',value:null,prev:10},{label:'12/02',value:0,prev:null}] };
  const html = renderToStaticMarkup(React.createElement(module[name], {title:'대표 그래프',height:300,format:String,tick:String,...props}));
  assert(html.includes('height="300"'), `${name}: 대표 그래프 높이`);
  assert(!/NaN|Infinity/.test(html), `${name}: 누락과 0`);
}
// 누적합 축과 누락 채널을 검사한다.
const {LineChart} = await server.ssrLoadModule('/src/components/ui/LineChart.tsx');
const stacked = (values) => renderToStaticMarkup(React.createElement(LineChart,{title:'메시지',height:300,labels:['12/01'],format:String,series:[{name:'실패',values:[1]}],stackedBars:[{name:'문자',values:[values[0]]},{name:'메일',values:[values[1]]}]}));
const stackedHtml=stacked([100,200]);
assert(stackedHtml.includes('12/01 · 문자 100'));assert(stackedHtml.includes('12/01 · 메일 200'));
assert(stackedHtml.includes('300</text>'),'개별 채널 최대가 아닌 누적합 축');
assert(!/NaN|Infinity/.test(stackedHtml));
assert(!stacked([100,null]).includes('12/01 · 문자 100'),'누락 채널이 있는 날은 불완전 누적막대 생략');
console.log('PASS: 메시지 채널 누적합 축/실패선/누락 채널');
// 실제 시각 없는 접수와 대기시간 합계를 실행 구간으로 만들지 않는다.
const {BriefLanes} = await server.ssrLoadModule('/src/components/ai/BriefLanes.tsx');
const node = {runNo:'run',agentCd:'OPERATIONS_MEETING',acceptedAt:'2026-12-26T10:00:00Z',startedAt:null,endedAt:null,status:'ACCEPTED',failureCd:null,durationMs:null,usage:{modelCallCnt:0,toolCallCnt:0},calls:[]};
const lanes = (run, children=[]) => renderToStaticMarkup(React.createElement(BriefLanes,{tree:{run,children},readAt:'2026-12-26T10:00:10Z',large:true,dense:true}));
assert(lanes(node).includes('아직 실제로 시작한 실행이 없어'));
const actual=lanes({...node,startedAt:'2026-12-26T10:00:02Z',endedAt:'2026-12-26T10:00:06Z',status:'SUCCEEDED',calls:[{kind:'MODEL',sn:1,startedAt:'2026-12-26T10:00:02Z',endedAt:'2026-12-26T10:00:06Z',waitMs:3000}]});
assert(!/NaN|Infinity/.test(actual));
assert(actual.includes('left:0%;width:100%'), '호출 시작·끝 그대로 사용');
assert(actual.includes('대기 시간은 합계만 제공되어'));
console.log('PASS: AI 접수만 있음/실제 호출구간/대기 위치 추정 금지');
console.log('PASS: 15 렌더링 사례, 빈 자료/0/음수/168시간 칸/6단계/누계/표 보기');
} finally {await server.close();}
