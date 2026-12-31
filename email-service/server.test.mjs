import {test} from 'node:test';
import assert from 'node:assert/strict';
import {createServer} from './server.mjs';
const token='synthetic-internal-token-not-a-real-secret';
const receiptId='12345678-0000-4000-8000-000000000001';
const order={number:'BS-00000000-0000-4000-8000-000000000001',recipient:'supplier@example.invalid',replyTo:'venue@example.invalid',
subject:'New order from Example (Order #BS-00000000-0000-4000-8000-000000000001)',html:'<p>Example order</p>',
csv:Buffer.from('index,product_code\r\n0,TEST').toString('base64'),pdf:Buffer.from('%PDF-1.7 synthetic').toString('base64')};
async function run(t,config) {
 const server=createServer({token,apiKey:'synthetic-key',from:'orders@example.invalid',enabled:true,...config});
 await new Promise(resolve=>server.listen(0,'127.0.0.1',resolve));
 t.after(()=>new Promise(resolve=>{server.close(resolve);server.closeAllConnections();}));
 const url='http://127.0.0.1:'+server.address().port;
 const call=(path,body,auth=token)=>fetch(url+path,{method:body===undefined?'GET':'POST',
 headers:{Authorization:'Bearer '+auth,'Content-Type':'application/json'},...(body===undefined?{}:{body:JSON.stringify(body)})});
 return call;
}
test('health is independent; configuration and authentication gates prevent calls',async t=>{
 let called=0; const call=await run(t,{enabled:false,sendFetch:async()=>{called++;}});
 assert.equal((await call('/health',undefined,'bad')).status,200);
 assert.equal((await call('/status',undefined,'bad')).status,401);
 const r=await call('/send',order);assert.equal(r.status,503);assert.deepEqual(await r.json(),{code:'not_configured',attempted:false});
 assert.equal(called,0);
});
test('sends exact attachments and reply-to through fixed endpoint and idempotency key',async t=>{
 let captured; const call=await run(t,{sendFetch:async (url,options)=>{captured={url,options};return new Response(JSON.stringify({id:receiptId}),{status:200});}});
 assert.equal((await call('/status')).status,200);
 const r=await call('/send',order);assert.equal(r.status,200);assert.equal((await r.json()).messageId,receiptId);
 assert.equal(captured.url,'https://api.resend.com/emails');assert.equal(captured.options.headers['Idempotency-Key'],'barstock-order/'+order.number);
 const body=JSON.parse(captured.options.body);assert.deepEqual(body.to,[order.recipient]);assert.deepEqual(body.reply_to,[order.replyTo]);
 assert.equal(body.from,'BarStock <orders@example.invalid>');assert.equal(body.attachments[0].content,order.csv);assert.equal(body.attachments[1].content,order.pdf);
 assert.equal((await (await call('/status')).json()).latest,'accepted');
});
test('invalid input and unauthorized calls never contact provider',async t=>{
 let called=0;const call=await run(t,{sendFetch:async()=>{called++;}});
 assert.equal((await call('/send',order,'no')).status,401);
 const r=await call('/send',{...order,recipient:'supplier@example.invalid\nBcc: other@example.invalid'});
 assert.equal(r.status,400);assert.equal((await r.json()).attempted,false);assert.equal(called,0);
});
test('provider rejection and ambiguous network failure are reported; health remains available',async t=>{
 let n=0;const call=await run(t,{sendFetch:async()=>{if(n++===0)return new Response('private provider error',{status:403});throw Error('network');}});
 let r=await call('/send',order);assert.equal(r.status,502);assert.deepEqual(await r.json(),{code:'provider_rejected',attempted:true});
 assert.equal((await (await call('/status')).json()).latest,'provider_rejected');
 r=await call('/send',order);assert.equal(r.status,502);assert.deepEqual(await r.json(),{code:'provider_uncertain',attempted:true});
 assert.equal((await call('/health')).status,200);
});
test('new PO references are accepted with exact filenames; legacy references remain supported',async t=>{
 let sent=[];const call=await run(t,{sendFetch:async(url,options)=>{sent.push({key:options.headers['Idempotency-Key'],body:JSON.parse(options.body)});return new Response(JSON.stringify({id:receiptId}),{status:200})}});
 const number='POI7LC000015U';
 const newOrder={...order,number,subject:'New order from Example (Order #'+number+')'};
 assert.equal((await call('/send',newOrder)).status,200);
 assert.equal(sent[0].key,'barstock-order/'+number);
 assert.deepEqual(sent[0].body.attachments.map(x=>x.filename),[number+'-order.csv',number+'-order.pdf']);
 assert.equal((await call('/send',order)).status,200);
 assert.equal((await call('/send',{...newOrder,number:'POI7LC15U'})).status,400);
 assert.equal(sent.length,2);
});

test('private delivery lookup uses only fixed GET, status-only key and exact receipt binding',async t=>{
 let captured;
 const call=await run(t,{statusApiKey:'synthetic-status-key',sendFetch:async()=>{throw Error('must not send')},statusFetch:async(url,options)=>{
 captured={url,options};return new Response(JSON.stringify({object:'email',id:receiptId,to:[order.recipient],subject:order.subject,last_event:'delivered',html:'private message'}),{status:200})}});
 const input={messageId:receiptId,recipient:order.recipient,subject:order.subject};
 assert.equal((await call('/delivery-status',input,'bad')).status,401);
 assert.equal((await call('/delivery-status',{...input,messageId:'../emails'})).status,400);
 assert.equal(captured,undefined);
 const r=await call('/delivery-status',input);assert.equal(r.status,200);
 assert.deepEqual(await r.json(),{code:'verified',messageId:receiptId,deliveryStatus:'DELIVERED'});
 assert.equal(captured.url,'https://api.resend.com/emails/'+receiptId);assert.equal(captured.options.method,'GET');
 assert.equal(captured.options.headers.Authorization,'Bearer synthetic-status-key');
 assert.equal((await call('/delivery-status',input)).status,503);
});
test('lookup rejects wrong recipient or subject without exposing provider body',async t=>{
 const call=await run(t,{statusApiKey:'synthetic-status-key',statusFetch:async()=>new Response(JSON.stringify({object:'email',id:receiptId,to:['other@example.invalid'],subject:order.subject,last_event:'bounced'}),{status:200})});
 const r=await call('/delivery-status',{messageId:receiptId,recipient:order.recipient,subject:order.subject});
 assert.equal(r.status,404);assert.deepEqual(await r.json(),{code:'receipt_unverified'});
});
test('bounce, missing permissions and ambiguity never trigger a send',async t=>{
 let calls=0;
 const missing=await run(t,{statusFetch:async()=>{calls++}});
 const input={messageId:receiptId,recipient:order.recipient,subject:order.subject};
 assert.equal((await missing('/delivery-status',input)).status,503);assert.equal(calls,0);
 const call=await run(t,{statusApiKey:'synthetic-status-key',sendFetch:async()=>{throw Error('must not send')},statusFetch:async()=>new Response(JSON.stringify({object:'email',id:receiptId,to:[order.recipient],subject:order.subject,last_event:'bounced'}),{status:200})});
 assert.deepEqual(await (await call('/delivery-status',input)).json(),{code:'verified',messageId:receiptId,deliveryStatus:'BOUNCED'});
});

const managersReport={reference:'12345678-1000-4000-8000-000000000001',
 recipient:'manager@example.invalid',location:'Example & <Cafe>',date:'2026-12-30',
 pdf:Buffer.from('%PDF-1.7 synthetic report').toString('base64')};
test('Managers Notes is independently disabled until authorized; existing order route stays ready',async t=>{
 let sent=0;const call=await run(t,{sendFetch:async()=>{sent++;return new Response(JSON.stringify({id:receiptId}),{status:200})}});
 assert.equal((await call('/report-status')).status,503);
 assert.deepEqual(await (await call('/send-managers-report',managersReport)).json(),{code:'not_configured',attempted:false});
 assert.equal(sent,0);
 assert.equal((await call('/send',order)).status,200);assert.equal(sent,1);
});
test('report contract produces exactly one PDF attachment, escaped HTML, unique subject and isolated idempotency',async t=>{
 let captured;
 const call=await run(t,{reportEnabled:true,sendFetch:async(url,options)=>{
 captured={url,options,body:JSON.parse(options.body)};return new Response(JSON.stringify({id:receiptId}),{status:200})}});
 assert.equal((await call('/report-status')).status,200);
 const r=await call('/send-managers-report',{...managersReport,from:'bad@other.invalid',subject:'injected',html:'<script>unexpected</script>'});
 assert.equal(r.status,200);assert.equal((await r.json()).messageId,receiptId);
 assert.equal(captured.url,'https://api.resend.com/emails');
 assert.equal(captured.options.headers['Idempotency-Key'],'barstock-managers-report/'+managersReport.reference);
 assert.equal(captured.body.from,'BarStock <orders@example.invalid>');
 assert.deepEqual(captured.body.to,[managersReport.recipient]);
 assert.equal(captured.body.subject,'Example & <Cafe> — Managers Notes | 30/12/2026 [Report #'+managersReport.reference+']');
 assert.match(captured.body.html,/Example &amp; &lt;Cafe&gt;/);
 assert.doesNotMatch(captured.body.html,/unexpected|<script>/);
 assert.deepEqual(captured.body.attachments,[{filename:'Managers-Notes-2026-12-30.pdf',content:managersReport.pdf}]);
 assert.equal((await (await call('/status')).json()).latest,'none');
 assert.equal((await (await call('/report-status')).json()).latest,'accepted');
});
test('invalid report dates/recipients/documents and unauthenticated calls never contact provider',async t=>{
 let sent=0;const call=await run(t,{reportEnabled:true,sendFetch:async()=>{sent++;}});
 assert.equal((await call('/send-managers-report',managersReport,'invalid')).status,401);
 for(const invalid of [{date:'2026-02-31'},{date:'../../other'},{location:'\nBcc: other@example.invalid'},
   {recipient:'a@example.invalid,b@example.invalid'},{reference:'not-a-uuid'},{pdf:Buffer.from('plain text').toString('base64')}]) {
   const r=await call('/send-managers-report',{...managersReport,...invalid});
   assert.equal(r.status,400);assert.equal((await r.json()).attempted,false);
 }
 assert.equal(sent,0);
});
test('report transport uncertainty does not leak provider response; same idempotency key on retry',async t=>{
 let keys=[];const call=await run(t,{reportEnabled:true,sendFetch:async(url,options)=>{keys.push(options.headers['Idempotency-Key']);throw Error('network');}});
 const r=await call('/send-managers-report',managersReport);
 assert.deepEqual(await r.json(),{code:'provider_uncertain',attempted:true});
 assert.equal(keys.length,1);assert.equal(keys[0],'barstock-managers-report/'+managersReport.reference);
});

const reportV3={
 state:'FINALIZED',toastState:'FINAL',updated:'31/12/2026 00:01',priorDate:'31/12/2025',
 total:{current:'€6,265.77',prior:'€5,000.00',delta:'+€1,265.77',percent:'+25.32%',tone:'positive'},
 food:{current:'€2,088.94',prior:'€2,200.00',delta:'-€111.06',percent:'-5.05%',tone:'negative'},
 pending:'1',diagnostics:['Carried: 1','Missing: 0','Duplicates excluded: 2','Unknown categories: 0','Prior-date pending: 0'],
 sections:[{title:'Opening',responsible:'Example <manager>',notes:[{text:'Fictional & <script>alert(1)</script>\nSecond line',attribution:'Initials: EM | Example & Manager | 31/12/2026 00:01'}]},
   {title:'Closing',responsible:'Example Manager',notes:[]},{title:'Kitchen',responsible:'Example Chef',notes:[]}],
 closing:[{label:'Safe counted',completed:true,attribution:'Initials: EM | Manager: Example Manager | Recorded by: Example Admin'},
 {label:'Aprobation of Daily Hs',completed:false,attribution:''}],finalized:'31/12/2026 00:01 | Example Admin'
};
test('v3 report uses structured escaped dashboard HTML, same PDF and receipt identity, plus text fallback',async t=>{
 let captured;
 const call=await run(t,{reportEnabled:true,sendFetch:async(url,options)=>{
   captured={url,options,body:JSON.parse(options.body)};return new Response(JSON.stringify({id:receiptId}),{status:200})}});
 assert.equal((await (await call('/report-status')).json()).reportTemplate,3);
 const r=await call('/send-managers-report-v3',{...managersReport,report:reportV3,html:'<script>ignored</script>',subject:'injected'});
 assert.equal(r.status,200);assert.equal(captured.options.headers['Idempotency-Key'],'barstock-managers-report/'+managersReport.reference);
 assert.equal(captured.body.subject,'Example & <Cafe> — Managers Notes | 30/12/2026 [Report #'+managersReport.reference+']');
 for(const part of ['TOTAL SALES','FOOD SALES','CHECKS PENDING','Closing Check List','Aprobation of Daily Hs','COMPLETE','PENDING','50%','+€1,265.77','-€111.06','+25.32%','-5.05%','Example &lt;manager&gt;','&lt;script&gt;alert(1)&lt;/script&gt;','<br>Second line','Recorded by: Example Admin'])
   assert.ok(captured.body.html.includes(part),part);
 assert.doesNotMatch(captured.body.html,/<script>|ignored|Daily Manager Tasks|src=|href=/);
 assert.match(captured.body.text,/TOTAL SALES: €6,265\.77/);assert.match(captured.body.text,/Aprobation of Daily Hs — PENDING/);
 assert.deepEqual(captured.body.attachments,[{filename:'Managers-Notes-2026-12-30.pdf',content:managersReport.pdf}]);
 if(process.env.MANAGERS_EMAIL_SAMPLE){
   const {writeFileSync}=await import('node:fs');writeFileSync(process.env.MANAGERS_EMAIL_SAMPLE,captured.body.html);
 }
 // Updated service still produces the exact old plain body for an archived v1/v2 report.
 await call('/send-managers-report',{...managersReport,report:reportV3});
 assert.equal(captured.body.text,'Managers Notes | 30/12/2026\nPlease find attached the finalized Managers Notes report for this business day.\nKind regards,\nBarStock');
 assert.doesNotMatch(captured.body.html,/TOTAL SALES|Closing Check List/);
});
test('v3 rejects missing/invalid data before the provider, never silently downgrades',async t=>{
 let sent=0;const call=await run(t,{reportEnabled:true,sendFetch:async()=>{sent++}});
 for(const report of [null,{...reportV3,state:'DRAFT'},{...reportV3,toastState:'PROVISIONAL'},
   {...reportV3,total:{...reportV3.total,tone:'<script>'}},{...reportV3,sections:[]},
   {...reportV3,sections:[{title:'Opening',responsible:'A',notes:[{text:'X'.repeat(1001),attribution:'Y'}]},...reportV3.sections.slice(1)]}]) {
   const r=await call('/send-managers-report-v3',{...managersReport,report});
   assert.equal(r.status,400);assert.equal((await r.json()).attempted,false);
 }
 assert.equal(sent,0);
});
