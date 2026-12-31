import { randomUUID, createHash, timingSafeEqual } from 'node:crypto';
import { performance } from 'node:perf_hooks';
const allowedRoutes = new Set(['GET /health','GET /status','POST /send','POST /send-managers-report','POST /send-managers-report-v3','GET /report-status','POST /delivery-status']);
const bins = [1,5,10,20,50,100,200,500,1000,2000,5000,10000,30000,60000,120000,300000,600000,3600000];
const bucketMs=10000;
const hash=value=>createHash('sha256').update(value).digest();
export function readTelemetryConfig(env) {
  if (env.MYADMIN_TELEMETRY_ENABLED !== 'true') return null;
  try {
    const token = env.MYADMIN_TELEMETRY_READ_TOKEN || '';
    const interval = Number(env.MYADMIN_TELEMETRY_LATENCY_WINDOW_SECONDS || 60);
    const environment = env.MYADMIN_TELEMETRY_ENVIRONMENT || 'production';
    const version = env.MYADMIN_TELEMETRY_VERSION || 'unknown';
    const commit = env.RAILWAY_GIT_COMMIT_SHA || 'unknown';
    if(token===env.MAIL_INTERNAL_TOKEN||!/^[A-Za-z0-9_-]{32,256}$/.test(token)||!Number.isInteger(interval)||interval<30||interval>3600||
      !['production','test','development'].includes(environment)) return null;
    return {tokenHash:hash('Bearer '+token),interval,environment,version:/^[A-Za-z0-9][A-Za-z0-9._+-]{0,63}$/.test(version)?version:'unknown',
      commit:/^[0-9a-f]{7,64}$/.test(commit)?commit:'unknown'};
  } catch {return null;}
}
function counts(){return {count:0,errors4:0,errors5:0};}
function histogram(){return {count:0,bins:Array(bins.length).fill(0)};}
function addCount(s,status){s.count++;if(status>=500)s.errors5++;else if(status>=400)s.errors4++;}
function addLatency(s,ms){s.count++;let i=bins.findIndex(b=>b>=ms);s.bins[i<0?bins.length-1:i]++;}
function merge(s,h){s.count+=h.count;for(let i=0;i<bins.length;i++)s.bins[i]+=h.bins[i];}
function reportable(s){return s.count>0&&percentile(s,.99)<=600000;}
function percentile(s,q){let n=0;for(let i=0;i<bins.length;i++){n+=s.bins[i];if(n>=Math.ceil(s.count*q))return bins[i];}return bins.at(-1);}

// Explicit opt-in; memory-only fixed aggregates. No worker, network, reset-on-read or arbitrary labels.
export function createTelemetry(config,{now=()=>performance.now()}={}) {
  if(!config)return null;
  const instance=randomUUID(),total=counts(),routes=new Map(),buckets=new Map();
  let accepted=0,failed=0,resend='unknown',resendAt=-Infinity;
  return {
    authorized(header){return typeof header==='string'&&header.length<=263&&timingSafeEqual(hash(header),config.tokenHash);},
    request(route,status,ms){
      addCount(total,status);
      const time=now(),key=Math.floor(time/bucketMs),cutoff=Math.floor((time-config.interval*1000)/bucketMs);
      for(const k of buckets.keys())if(k<cutoff)buckets.delete(k);
      if(!buckets.has(key))buckets.set(key,{total:histogram(),routes:new Map()});
      const b=buckets.get(key);addLatency(b.total,ms);
      if(allowedRoutes.has(route)){
        if(!routes.has(route))routes.set(route,counts());addCount(routes.get(route),status);
        if(!b.routes.has(route))b.routes.set(route,histogram());addLatency(b.routes.get(route),ms);
      }
    },
    email(outcome,dependency){
      if(outcome==='accepted')accepted++;
      if(outcome==='failed')failed++;
      if(['up','down','unknown'].includes(dependency)){resend=dependency;resendAt=now();}
    },
    snapshot(){
      const cutoff=now()-config.interval*1000,firstBucket=Math.floor(cutoff/bucketMs);
      const h=histogram(),routeHist=new Map();
      for(const [key,b] of buckets){if(key<firstBucket)continue;merge(h,b.total);
        for(const [name,hist] of b.routes){if(!routeHist.has(name))routeHist.set(name,histogram());merge(routeHist.get(name),hist);}}
      const metrics={requests_total:total.count,errors_total:total.errors4+total.errors5,requests_4xx:total.errors4,requests_5xx:total.errors5,
        uptime_seconds:Math.floor(process.uptime()),memory_bytes:process.memoryUsage().heapUsed,
        email_accepted:accepted,email_failed:failed};
      if(reportable(h)){metrics.latency_p50_ms=percentile(h,.5);metrics.latency_p95_ms=percentile(h,.95);metrics.latency_p99_ms=percentile(h,.99);}
      return {schema_version:1,batch_id:randomUUID(),instance_id:instance,counter_mode:'cumulative',captured_at:new Date().toISOString(),
        application:'barstock',service:'email-service',environment:config.environment,version:config.version,commit:config.commit,
        interval_seconds:config.interval,metrics,dependencies:{resend:resendAt>=cutoff?resend:'unknown'},
        routes:[...routeHist].filter(([,hist])=>reportable(hist)).map(([route,hist])=>({route,requests:routes.get(route).count,errors:routes.get(route).errors4+routes.get(route).errors5,
          p50_ms:percentile(hist,.5),p95_ms:percentile(hist,.95),p99_ms:percentile(hist,.99)}))};
    }
  };
}
