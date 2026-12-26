import { useState } from "react";
import { BiDataTable } from "./BiDataTable";
import { biValue } from "./biValue";
import s from "./BiCharts.module.css";
export type HeatCell={day:number;hour:number;value:number|null};
const days=["월","화","수","목","금","토","일"];
export function HeatMap({label,cells,format=String}:{label:string;cells:HeatCell[];format?:(n:number)=>string}) {
 const [tip,setTip]=useState(""); const max=Math.max(1,...cells.map(c=>c.value??0));
 const all=days.flatMap((day,d)=>Array.from({length:24},(_,hour)=>({day,hour,value:cells.find(c=>c.day===d&&c.hour===hour)?.value})));
 return <figure className={s.chart}><figcaption>{label}</figcaption><div className={s.legend}>색 범례: 자료 없음(회색) · 0(옅음) → {format(max)}(진함)</div><div className={s.heat}><span/>{Array.from({length:24},(_,h)=><span key={h}>{h}시</span>)}{days.map(day=><div key={day} style={{display:"contents"}}><b>{day}</b>{all.filter(c=>c.day===day).map(c=>{const text=`${day}요일 ${c.hour}시: ${biValue(c.value,format)}`;return <button key={c.hour} className={s.cell} aria-label={text} title={text} style={{background:c.value==null?"var(--c-bi-missing)":`color-mix(in srgb, var(--c-bi-neutral) ${10+90*Math.max(0,c.value)/max}%, var(--c-surface))`}} onFocus={()=>setTip(text)} onBlur={()=>setTip("")} onMouseEnter={()=>setTip(text)} onMouseLeave={()=>setTip("")}/>;})}</div>)}</div><p className={s.tip} role="status">{tip}</p><BiDataTable label={label} heads={["요일","시간","값"]} rows={all.map(c=>[c.day,c.hour,biValue(c.value,format)])}/></figure>;
}
