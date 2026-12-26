import { BiDataTable } from "./BiDataTable";
import { biValue } from "./biValue";
import s from "./BiCharts.module.css";
const FLOW_STAGES=["주문","결제","출고 요청","출고","배송 완료","구매 확정"] as const;
export type FlowStage={name:typeof FLOW_STAGES[number];count:number|null;dwell:string|null;blocked:number|null};
export function StageFlow({label,stages,onSelect}:{label:string;stages:FlowStage[];onSelect:(stage:FlowStage["name"])=>void}) {
 const rows=FLOW_STAGES.map(name=>stages.find(x=>x.name===name)??{name,count:null,dwell:null,blocked:null});
 return <section aria-label={label}><h3>{label}</h3><ol className={s.flow}>{rows.map((v,i)=><li key={v.name}><button type="button" onClick={()=>onSelect(v.name)} aria-label={`${v.name} 목록 보기`}><b>{i+1}. {v.name} →</b><span>{biValue(v.count)}건</span><span>머문 시간 {v.dwell??"자료 없음"}</span><span>막힘 {biValue(v.blocked)}건</span></button></li>)}</ol><BiDataTable label={label} heads={["단계","건수","머문 시간","막힌 건수"]} rows={rows.map(v=>[v.name,biValue(v.count),v.dwell,biValue(v.blocked)])}/></section>;
}
