import { test } from 'node:test';
import assert from 'node:assert/strict';
import { once } from 'node:events';
import { createTelemetry, readTelemetryConfig } from './telemetry.mjs';
import { createServer } from './server.mjs';
const token='synthetic-key-012345678901234567890';
const env={MYADMIN_TELEMETRY_ENABLED:'true',MYADMIN_TELEMETRY_READ_TOKEN:token};
test('explicit opt-in, independent token, bounded latency window',()=>{
  assert.equal(readTelemetryConfig({}),null);
  assert.equal(readTelemetryConfig({...env,MYADMIN_TELEMETRY_READ_TOKEN:'short'}),null);
  assert.equal(readTelemetryConfig({...env,MAIL_INTERNAL_TOKEN:token}),null);
  assert.equal(readTelemetryConfig(env).interval,60);
  assert.equal(readTelemetryConfig({...env,MYADMIN_TELEMETRY_LATENCY_WINDOW_SECONDS:'300'}).interval,300);
  assert.equal(readTelemetryConfig({...env,MYADMIN_TELEMETRY_LATENCY_WINDOW_SECONDS:'5'}),null);
});
test('real local pull endpoint is disabled by default, authenticated and read-only',async()=>{
  for(const enabled of [false,true]){
    const telemetry=enabled?createTelemetry(readTelemetryConfig(env)):null;
    const server=createServer({telemetry,sendFetch:async()=>{throw new Error('provider must not be called');}});
    server.listen(0,'127.0.0.1');await once(server,'listening');
    try{
      const base='http://127.0.0.1:'+server.address().port;
      const auth={Authorization:'Bearer '+token};
      assert.equal((await fetch(base+'/internal/telemetry',{headers:auth})).status,enabled?200:404);
      assert.equal((await fetch(base+'/internal/telemetry')).status,enabled?401:404);
      assert.equal((await fetch(base+'/internal/telemetry',{method:'POST',headers:auth})).status,404);
      assert.equal((await fetch(base+'/internal/telemetry?token=bogus',{headers:auth})).status,404);
      assert.equal((await fetch(base+'/health')).status,200);
      assert.equal((await fetch(base+'/send',{method:'POST'})).status,401);
      if(enabled){
        const first=await fetch(base+'/internal/telemetry',{headers:auth});assert.match(first.headers.get('cache-control'),/no-store/);
        const a=await first.json(), b=await (await fetch(base+'/internal/telemetry',{headers:auth})).json();
        assert.equal(a.instance_id,b.instance_id);assert.notEqual(a.batch_id,b.batch_id);
        assert.equal(b.counter_mode,'cumulative');assert.equal(a.metrics.requests_total,2);assert.equal(b.metrics.requests_total,2);
      }
    }finally{server.close();}
  }
});
test('privacy, monotonic counters and rolling observations expire without read mutation',()=>{
  let now=100000;
  const telemetry=createTelemetry(readTelemetryConfig(env),{now:()=>now});
  telemetry.request('POST /send',502,110);telemetry.request('GET /private/customer@example.invalid',200,5);
  telemetry.email('failed','down');
  const first=telemetry.snapshot();assert.equal(first.metrics.requests_total,2);assert.equal(first.metrics.email_failed,1);
  assert.equal(first.routes.length,1);assert.equal(first.routes[0].route,'POST /send');assert.equal(first.dependencies.resend,'down');
  assert.ok(!JSON.stringify(first).includes('customer@example.invalid'));assert.ok(!JSON.stringify(first).includes(token));
  now+=80000;const later=telemetry.snapshot();assert.equal(later.metrics.requests_total,2);assert.equal(later.metrics.email_failed,1);
  assert.ok(!('latency_p95_ms' in later.metrics));assert.equal(later.dependencies.resend,'unknown');assert.equal(later.routes.length,0);
  telemetry.request('GET /health',200,700000);const overflow=telemetry.snapshot();
  assert.equal(overflow.metrics.requests_total,3);assert.ok(!('latency_p99_ms' in overflow.metrics));assert.equal(overflow.routes.length,0);
});
