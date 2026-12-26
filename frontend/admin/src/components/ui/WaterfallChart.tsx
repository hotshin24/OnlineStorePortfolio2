import { BiDataTable } from "./BiDataTable";
import s from "./BiCharts.module.css";
export type WaterStep = { key: string; name: string; value: number; total?: boolean };
export function WaterfallChart({label,steps,format,showTable=true}:{label:string;steps:WaterStep[];format:(n:number)=>string;showTable?:boolean}) {
 const bars=steps.reduce<(WaterStep & {start:number;end:number})[]>((out,step)=>{const start=step.total?0:(out.at(-1)?.end??0); return [...out,{...step,start,end:start+step.value}];},[]);
 const lo=Math.min(0,...bars.flatMap(b=>[b.start,b.end])),hi=Math.max(1,...bars.flatMap(b=>[b.start,b.end]));
 const y=(n:number)=>330-(n-lo)/(hi-lo)*280, w=680/Math.max(1,bars.length);
 return <figure className={s.chart}><figcaption>{label}</figcaption>{!steps.length?<p>자료 없음</p>:<svg className={s.plot} viewBox="0 0 760 400" role="img" aria-label={label}><line x1="40" x2="740" y1={y(0)} y2={y(0)} stroke="var(--c-line)"/>{bars.map((b,i)=><g key={b.key} tabIndex={0}><title>{`${b.name}: ${format(b.value)}, 누계 ${format(b.end)}`}</title><rect x={50+i*w} y={Math.min(y(b.start),y(b.end))} width={w*.65} height={Math.max(1,Math.abs(y(b.start)-y(b.end)))} fill={b.total?"var(--c-bi-neutral)":b.value<0?"var(--c-bi-down)":"var(--c-bi-up)"}/>{i<bars.length-1&&<line x1={50+i*w+w*.65} x2={50+(i+1)*w} y1={y(b.end)} y2={y(b.end)} stroke="var(--c-text-muted)" strokeDasharray="4 3"/>}<text x={50+i*w} y={Math.min(y(b.start),y(b.end))-8}>{format(b.value)}</text><text x={50+i*w} y="365">{b.name}</text></g>)}</svg>}{showTable && <BiDataTable label={label} heads={["단계","증감/합계","누계"]} rows={bars.map(b=>[b.name,format(b.value),format(b.end)])}/>}</figure>;
}
