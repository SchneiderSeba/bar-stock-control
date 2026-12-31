type SummaryDay={state:'UNAVAILABLE'|'PROVISIONAL'|'FINAL';todayFood:number|null;todayTotal:number|null;priorTotal:number|null}
const euro=new Intl.NumberFormat('en-IE',{style:'currency',currency:'EUR',minimumFractionDigits:2})
export function formatSalesMoney(value:number|null){return value===null?'—':euro.format(value)}
export function formatSalesDelta(value:number|null){
 if(value===null)return '—'
 return value>0?'+'+euro.format(value):euro.format(value)
}
export function weekSalesSummary(rows:SummaryDay[]){
 const final=rows.filter(r=>r.state==='FINAL'&&r.todayFood!==null&&r.todayTotal!==null&&r.priorTotal!==null)
 function sum(field:'todayFood'|'todayTotal'|'priorTotal'){return final.length===0?null:final.reduce((acc,r)=>acc+Math.round(r[field]!*100),0)/100}
 return {coverage:final.length,food:sum('todayFood'),total:sum('todayTotal'),prior:sum('priorTotal')}
}
