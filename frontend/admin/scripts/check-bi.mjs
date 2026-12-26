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
console.log('PASS: 15 렌더링 사례, 빈 자료/0/음수/168시간 칸/6단계/누계/표 보기');
} finally {await server.close();}
