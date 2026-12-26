import { BiDataTable } from "./BiDataTable";
import { biValue } from "./biValue";
import s from "./BiCharts.module.css";
export function HalfGauge({label,value,max=100,target,format=String}:{label:string;value:number|null;max?:number;target?:number;format?:(n:number)=>string}) {
 const ratio=(n:number)=>Math.max(0,Math.min(1,n/Math.max(1,max))); const a=target==null?0:Math.PI*(1-ratio(target));
 return <figure className={s.chart}><figcaption>{label}</figcaption><svg viewBox="0 0 240 150" className={s.plot} role="img" aria-label={`${label}: ${biValue(value,format)}, 목표 ${biValue(target,format)}`}><path d="M 20 120 A 100 100 0 0 1 220 120" fill="none" stroke="var(--c-bi-missing)" strokeWidth="18"/>{value!=null&&<path d="M 20 120 A 100 100 0 0 1 220 120" fill="none" stroke="var(--c-bi-neutral)" strokeWidth="18" pathLength="100" strokeDasharray={`${ratio(value)*100} 100`}/ >}{target!=null&&<line x1={120+84*Math.cos(a)} y1={120-84*Math.sin(a)} x2={120+114*Math.cos(a)} y2={120-114*Math.sin(a)} stroke="var(--c-bi-down)" strokeWidth="3"/>}<text x="120" y="105" textAnchor="middle">{biValue(value,format)}</text><text x="120" y="142" textAnchor="middle">목표 {biValue(target,format)}</text></svg><BiDataTable label={label} heads={["값","목표","최대"]} rows={[[biValue(value,format),biValue(target,format),format(max)]]}/></figure>;
}
