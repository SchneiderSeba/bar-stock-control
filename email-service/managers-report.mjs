// Versioned, data-only Managers Notes template. Every dynamic field is escaped;
// callers cannot supply HTML, sender, subject, URLs, CSS or attachment filenames.
const esc = value => String(value).replace(/[&<>"']/g,c=>({'&':'&amp;','<':'&lt;','>':'&gt;','"':'&quot;',"'":'&#39;'}[c]));
const multiline = value => esc(value).replace(/\r\n|\r|\n/g,'<br>');
const string = (s,max) => typeof s === 'string' && s.length <= max && !/[\x00-\x08\x0b\x0c\x0e-\x1f\x7f]/.test(s);
const arr = (a,id,max) => Array.isArray(a) && a.length<=max && a.every(id);
const money = v => string(v,64) && /^(?:—|[+-]?€[0-9,]+\.\d{2})$/.test(v);
const percent = v => string(v,64) && /^(?:—|[+-]?\d+\.\d{2}%)$/.test(v);
const metric = m => m && money(m.current)&&m.current!=='—'&&money(m.prior)&&m.prior!=='—'&&money(m.delta)&&m.delta!=='—'&&percent(m.percent)&&['positive','negative','neutral'].includes(m.tone);
export function validReportV3(p){
  return p && p.state==='FINALIZED' && p.toastState==='FINAL' && string(p.updated,40) && string(p.priorDate,15)
    && metric(p.total) && metric(p.food) && string(p.pending,15) && arr(p.diagnostics,v=>string(v,200),10)
    && arr(p.sections,s=>s && ['Opening','Closing','Kitchen'].includes(s.title) && string(s.responsible,120)
      && arr(s.notes,n=>n && string(n.text,1000) && string(n.attribution,512),20),3)
    && p.sections.length===3 && new Set(p.sections.map(s=>s.title)).size===3
    && arr(p.closing,t=>t && string(t.label,120) && typeof t.completed==='boolean' && string(t.attribution,768),6)
    && string(p.finalized,256);
}
const colors={ink:'#152238',muted:'#4e5d6e',teal:'#10aa84',line:'#dae1e6',bg:'#f4f6f8',white:'#ffffff'};
const tone={positive:['#007f63','#e5f7f1'],negative:['#b02a37','#fdeeF0'],neutral:['#152238','#edf1f5']};
const pendingTone=['#91540c','#fff4de'];
const chip=(v,c,bg)=>'<span style="display:inline-block;font-size:11px;font-weight:bold;color:'+c+';background:'+bg+';border-radius:5px;padding:4px 7px">'+esc(v)+'</span>';
const cell=(html,style='')=>'<td valign="top" style="vertical-align:top;'+style+'">'+html+'</td>';
const table=(body,style='')=>'<table role="presentation" cellpadding="0" cellspacing="0" width="100%" style="width:100%;table-layout:fixed;border-collapse:separate;'+style+'">'+body+'</table>';
const row=(...cells)=>'<tr>'+cells.join('')+'</tr>';
const panel=(html,extra='')=>table(row(cell(html,'padding:14px;border:1px solid '+colors.line+';background:#fff;border-radius:10px;'+extra)));
const muted=(html)=>'<div style="font-size:12px;color:'+colors.muted+';line-height:1.45">'+html+'</div>';
const strong=(v)=>'<strong>'+esc(v)+'</strong>';
const metricPanel=(title,m,priorDate)=>{
  const [fg,bg]=tone[m.tone];
  return panel(muted(strong(title))+'<div style="font-size:24px;line-height:1.25;font-weight:bold;overflow-wrap:anywhere;margin:7px 0">'+esc(m.current)+'</div>'+
    muted('Prior • '+esc(priorDate))+strong(m.prior)+'<div style="background:'+bg+';color:'+fg+';padding:9px;margin-top:12px;border-radius:6px;overflow-wrap:anywhere">'+
    '<span style="font-size:11px">'+esc(title==='TOTAL SALES'?'Total variance':'Food variance')+'</span><br><strong>'+esc(m.delta)+'</strong><br><span style="font-size:12px">'+esc(m.percent)+'</span></div>','height:194px;');
};
const sectionPanel=(s,i)=>panel('<div style="font-size:16px;font-weight:bold;margin-bottom:8px">'+chip(String(i+2).padStart(2,'0'),'#007f63','#e5f7f1')+' &nbsp;'+esc(s.title)+'</div>'+
  muted('Responsible: '+strong(s.responsible))+
  (s.notes.length?s.notes.map(n=>'<div style="border-top:1px solid '+colors.line+';margin-top:10px;padding-top:10px;overflow-wrap:anywhere">'+multiline(n.text)+
   '<div style="margin-top:4px">'+muted(multiline(n.attribution))+'</div></div>').join(''):'<p style="color:'+colors.muted+';margin:10px 0 0">No notes recorded.</p>'));
const closingPanel=(closing,finalized)=>{
  const count=closing.filter(t=>t.completed).length,progress=closing.length?Math.round(count/closing.length*100):0;
  const rows=closing.map((t,i)=>{
    const [fg,bg]=t.completed?tone.positive:pendingTone;
    return '<div style="border-top:1px solid '+colors.line+';margin-top:10px;padding-top:10px;overflow-wrap:anywhere">'+
      table(row(cell(strong((i+1)+'. '+t.label),'width:66%;font-size:13px;padding-right:6px;'),cell(chip(t.completed?'COMPLETE':'PENDING',fg,bg),'text-align:right;')))+
      (t.attribution?'<div style="margin-top:5px">'+muted(multiline(t.attribution))+'</div>':'')+'</div>';
  }).join('');
  return panel('<div style="font-size:16px;font-weight:bold;margin-bottom:8px">'+chip('05','#007f63','#e5f7f1')+' &nbsp;Closing Check List</div>'+
    muted(strong(count+' of '+closing.length+' completed • '+progress+'%'))+
    table(row(cell('&nbsp;','background:'+colors.teal+';width:'+progress+'%;font-size:5px;line-height:5px;')+
      cell('&nbsp;','background:#edf1f5;width:'+(100-progress)+'%;font-size:5px;line-height:5px;')),
      'border-radius:6px;margin-top:6px;overflow:hidden;')+rows+'<div style="border-top:1px solid '+colors.line+';margin-top:10px;padding-top:10px">'+muted('Finalized: '+esc(finalized))+'</div>');
};
export function renderReportV3(input,label){
  const p=input.report;
  const header=table(row(cell('<div style="font-size:22px;font-weight:800;line-height:1.2">BARSTOCK / DAILY OPERATIONS</div>'+
    '<div style="color:#007f63;font-size:12px;font-weight:bold;margin:8px 0">MANAGERS NOTES</div>'+
    '<div style="font-size:20px;font-weight:bold;margin-bottom:8px;overflow-wrap:anywhere">'+esc(input.location)+'</div>'+chip('FINALIZED','#007f63','#e5f7f1'),
    'width:57%;padding:0 12px 12px 0;'),
    cell(panel(muted('BUSINESS DATE')+strong(label))+'<div style="height:5px"></div>'+panel(muted('LAST UPDATE')+strong(p.updated))+
      '<div style="margin-top:6px">'+chip('TOAST: '+p.toastState,'#007f63','#e5f7f1')+'</div>','width:43%;padding-bottom:12px;')));
  const kpis=table(row(cell(metricPanel('TOTAL SALES',p.total,p.priorDate),'width:33%;padding-right:6px;'),
    cell(metricPanel('FOOD SALES',p.food,p.priorDate),'width:33%;padding-right:6px;'),
    cell(panel(muted(strong('CHECKS PENDING'))+'<div style="font-size:24px;font-weight:bold;margin:7px 0">'+esc(p.pending)+'</div>'+
      p.diagnostics.map(v=>muted(esc(v))).join(''),'height:194px;'),'width:34%;')));
  const sections=p.sections.map((s,i)=>sectionPanel(s,i)+'<div style="height:8px"></div>').join('');
  const details=table(row(cell(sections,'width:55%;padding-right:8px;'),cell(closingPanel(p.closing,p.finalized),'width:45%;')));
  const html='<!doctype html><html lang="en"><head><meta charset="UTF-8"><meta name="viewport" content="width=device-width, initial-scale=1"></head><body style="margin:0"><div style="background:'+colors.bg+';padding:18px;font:14px Arial,sans-serif;color:'+colors.ink+';line-height:1.5">'+
    table(row(cell('<div style="height:4px;background:'+colors.teal+';margin-bottom:18px"></div>'+header+kpis+
      '<div style="height:14px"></div>'+details+
      '<p style="margin:15px 0 3px;color:'+colors.muted+';font-size:12px">The finalized PDF report is attached. • BarStock</p>')),
      'max-width:760px;margin:0 auto;')+'</div></body></html>';
  const lines=['BARSTOCK / DAILY OPERATIONS','MANAGERS NOTES | '+input.location+' | '+label,'FINALIZED | TOAST: '+p.toastState,'Last update: '+p.updated,
    '', 'TOTAL SALES: '+p.total.current+' | Prior '+p.priorDate+': '+p.total.prior+' | Total variance: '+p.total.delta+' ('+p.total.percent+')',
    'FOOD SALES: '+p.food.current+' | Prior '+p.priorDate+': '+p.food.prior+' | Food variance: '+p.food.delta+' ('+p.food.percent+')',
    'CHECKS PENDING: '+p.pending,...p.diagnostics];
  for(const s of p.sections)lines.push('',s.title,'Responsible: '+s.responsible,...(s.notes.length?s.notes.flatMap(n=>[n.text,n.attribution]):['No notes recorded.']));
  lines.push('','Closing Check List',p.closing.filter(t=>t.completed).length+' of '+p.closing.length+' completed',
    ...p.closing.flatMap((t,i)=>[(i+1)+'. '+t.label+' — '+(t.completed?'COMPLETE':'PENDING'),...(t.attribution?[t.attribution]:[])]),
    '', 'Finalized: '+p.finalized,'The finalized PDF report is attached.','BarStock');
  return {html,text:lines.join('\n')};
}
