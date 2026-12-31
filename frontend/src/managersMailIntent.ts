export type MailDeliveryStatus='READY'|'SENDING'|'SENT'|'UNCERTAIN'
type MailTarget={recipient:string;status:MailDeliveryStatus}
export type MailPanelIdentity={reportId:number|null;reportRevision:number;reportState:'DRAFT'|'FINALIZED';fingerprint:string;canSend:boolean;recipients:string[];deliveries:MailTarget[]}

export function remainingRecipients(panel:Pick<MailPanelIdentity,'recipients'|'deliveries'>):string[]{
 const byAddress=new Map(panel.deliveries.map(row=>[row.recipient,row.status]))
 // Only never attempted or explicitly rejected BEFORE provider contact. Uncertain actions must never resend.
 return panel.recipients.filter(addr=>!byAddress.has(addr)||byAddress.get(addr)==='READY')
}
export function readyToSend(panel:MailPanelIdentity,reportId:number|null,revision:number,state:'DRAFT'|'FINALIZED',reviewedFingerprint:string|null,checked:boolean):boolean{
 return checked&&state==='FINALIZED'&&panel.reportState==='FINALIZED'&&panel.reportId!==null&&panel.reportId===reportId&&
  panel.reportRevision===revision&&panel.fingerprint===reviewedFingerprint&&panel.canSend&&remainingRecipients(panel).length>0
}
