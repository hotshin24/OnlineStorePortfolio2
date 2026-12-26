import { useState } from "react";
import { BiDataTable } from "./BiDataTable";
import { biValue } from "./biValue";
import s from "./BiCharts.module.css";
export type ColumnSeries={key:string;label:string;color?:string};
export type ColumnPeriod={label:string;values:Record<string,number|null>};
export function StackedColumns({label,series,periods,format=String}:{label:string;series:ColumnSeries[];periods:ColumnPeriod[];format?:(n:number)=>string}) {
 const [hidden,setHidden]=useState<string[]>([]);const active=series.filter(v=>!hidden.includes(v.key));
 const limits=periods.map(p=>active.reduce((a,v)=>{const n=p.values[v.key]??0;return {pos:a.pos+Math.max(0,n),neg:a.neg+Math.min(0,n)};},{pos:0,neg:0}));
 const hi=Math.max(1,...limits.map(v=>v.pos)),lo=Math.min(0,...limits.map(v=>v.neg)),y=(n:number)=>330-(n-lo)/(hi-lo)*280,w=640/Math.max(1,periods.length);
 return <figure className={s.chart}><figcaption>{label}</figcaption><div className={s.legend}>{series.map((v,i)=><button key={v.key} type="button" aria-pressed={!hidden.includes(v.key)} onClick={()=>setHidden(hidden.includes(v.key)?hidden.filter(k=>k!==v.key):[...hidden,v.key])}><span style={{color:v.color??`var(--c-series-${i%5+1})`}}>■</span> {v.label}</button>)}</div>{!periods.length?<p>자료 없음</p>:<svg viewBox="0 0 760 400" className={s.plot} role="img" aria-label={label}>{periods.map((p,i)=>{let pos=0,neg=0;return <g key={i}>{active.map(v=>{const value=p.values[v.key];if(value==null)return null;const start=value>=0?pos:neg,end=start+value;if(value>=0)pos=end;else neg=end;return <rect key={v.key} x={60+i*w} y={Math.min(y(start),y(end))} width={w*.65} height={Math.max(1,Math.abs(y(end)-y(start)))} fill={v.color??`var(--c-series-${series.indexOf(v)%5+1})`} tabIndex={0}><title>{`${p.label} · ${v.label}: ${format(value)}`}</title></rect>;})}<text x={60+i*w} y="365">{p.label}</text>{active.length>0&&active.every(v=>p.values[v.key]==null)&&<text x={60+i*w} y="320">자료 없음</text>}</g>;})}</svg>}<BiDataTable label={label} heads={["기간",...series.map(v=>v.label)]} rows={periods.map(p=>[p.label,...series.map(v=>biValue(p.values[v.key],format))])}/></figure>;
}
