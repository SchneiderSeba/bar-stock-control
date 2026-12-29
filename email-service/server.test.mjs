import {test} from 'node:test';
import assert from 'node:assert/strict';
import {createServer} from './server.mjs';
const token='synthetic-internal-token-not-a-real-secret';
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
 let captured; const call=await run(t,{sendFetch:async (url,options)=>{captured={url,options};return new Response(JSON.stringify({id:'synthetic-receipt'}),{status:200});}});
 assert.equal((await call('/status')).status,200);
 const r=await call('/send',order);assert.equal(r.status,200);assert.equal((await r.json()).messageId,'synthetic-receipt');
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
 let sent=[];const call=await run(t,{sendFetch:async(url,options)=>{sent.push({key:options.headers['Idempotency-Key'],body:JSON.parse(options.body)});return new Response(JSON.stringify({id:'synthetic'}),{status:200})}});
 const number='POI7LC000015U';
 const newOrder={...order,number,subject:'New order from Example (Order #'+number+')'};
 assert.equal((await call('/send',newOrder)).status,200);
 assert.equal(sent[0].key,'barstock-order/'+number);
 assert.deepEqual(sent[0].body.attachments.map(x=>x.filename),[number+'-order.csv',number+'-order.pdf']);
 assert.equal((await call('/send',order)).status,200);
 assert.equal((await call('/send',{...newOrder,number:'POI7LC15U'})).status,400);
 assert.equal(sent.length,2);
});
