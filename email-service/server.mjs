import http from 'node:http';
import { timingSafeEqual } from 'node:crypto';
import { pathToFileURL } from 'node:url';
import { performance } from 'node:perf_hooks';
import { createTelemetry, readTelemetryConfig } from './telemetry.mjs';
import { validReportV3, renderReportV3 } from './managers-report.mjs';

const ORDER = /^(?:BS-[0-9A-F]{8}-[0-9A-F]{4}-[0-9A-F]{4}-[0-9A-F]{4}-[0-9A-F]{12}|PO[0-9A-Z]{4}[0-9]{6}[A-Z])$/;
const email = value => typeof value === 'string' && value.length <= 180 &&
  /^[^\s<>(),;"\\]+@[^\s<>(),;"\\]+\.[^\s<>(),;"\\]+$/.test(value);
const b64 = value => typeof value === 'string' && value.length > 0 &&
  value.length <= 2_100_000 && value.length % 4 === 0 && /^[A-Za-z0-9+/]+={0,2}$/.test(value);
const noControls = value => typeof value === 'string' && !/[\x00-\x1f\x7f]/.test(value);
const MAX_BODY = 5 * 1024 * 1024;
const MAX_IN_FLIGHT = 4;
const SEND_URL = 'https://api.resend.com/emails';
const RECEIPT = /^[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}$/i;
const deliveryStates = new Map(Object.entries({sent:'ACCEPTED',queued:'ACCEPTED',delivered:'DELIVERED',bounced:'BOUNCED',
  delivery_delayed:'DELAYED',failed:'FAILED',suppressed:'SUPPRESSED',complained:'COMPLAINED',opened:'ACTIVITY',clicked:'ACTIVITY'}));
const deliveryState = event => deliveryStates.get(event) ?? 'UNKNOWN';

// Report-specific contract: no client-controlled sender, subject, attachment name or HTML.
const reportSubject = input => input.location + ' — Managers Notes | ' + input.date.slice(8,10)+'/'+input.date.slice(5,7)+'/'+input.date.slice(0,4)+' [Report #'+input.reference+']';
const date = value => typeof value === 'string' && /^\d{4}-\d{2}-\d{2}$/.test(value) &&
  Number.isFinite(Date.parse(value)) && new Date(value).toISOString().slice(0,10) === value;
const escapeHtml = text => text.replace(/&/g,'&amp;').replace(/</g,'&lt;').replace(/>/g,'&gt;').replace(/"/g,'&quot;').replace(/'/g,'&#39;');
function validManagersReport(input){
  return input && typeof input.reference === 'string' && RECEIPT.test(input.reference) &&
    email(input.recipient) && noControls(input.location) && input.location.trim().length > 0 &&
    input.location.length <= 120 && date(input.date) && b64(input.pdf) &&
    Buffer.from(input.pdf,'base64').subarray(0,5).equals(Buffer.from('%PDF-'));
}
function managersPayload(input,from,modern){
  const label=input.date.slice(8,10)+'/'+input.date.slice(5,7)+'/'+input.date.slice(0,4);
  const v3=modern?renderReportV3(input,label):null;
  const legacy={from:'BarStock <'+from+'>',to:[input.recipient],subject:reportSubject(input),
    html:'<div style="font:15px Arial,sans-serif;color:#17251e"><h2 style="background:#126b49;color:white;padding:16px">'+escapeHtml(input.location)+'</h2>'+
      '<h3>Managers Notes | '+label+'</h3><p>Please find attached the finalized Managers Notes report for this business day.</p><p>Kind regards,<br>BarStock</p></div>',
    text:'Managers Notes | '+label+'\nPlease find attached the finalized Managers Notes report for this business day.\nKind regards,\nBarStock',
    attachments:[{filename:'Managers-Notes-'+input.date+'.pdf',content:input.pdf}]};
  return v3?{...legacy,...v3}:legacy;
}



export function createServer({ token, apiKey, statusApiKey, from, enabled = false, reportEnabled = false, sendFetch = fetch, statusFetch = fetch, sendTimeout = 8000, telemetry = null } = {}) {
  let active = 0;
  let latest = 'none', latestReport = 'none', nextLookupAt = 0;
  const configured = enabled && typeof token === 'string' && token.length >= 32 &&
    typeof apiKey === 'string' && apiKey.length > 5 && email(from);
  const reportConfigured = configured && reportEnabled;
  function safeAuth(req) {
    if (typeof token !== 'string' || token.length < 32) return false;
    const supplied = Buffer.from(req.headers.authorization || '');
    const expected = Buffer.from('Bearer ' + token);
    return supplied.length === expected.length && timingSafeEqual(supplied, expected);
  }
  function respond(res, status, code, extra = {}) {
    res.writeHead(status, {'Content-Type':'application/json','Cache-Control':'no-store'});
    res.end(JSON.stringify({code, ...extra}));
  }
  function reject(res, status, code) { respond(res, status, code, {attempted:false}); }
  const server = http.createServer(async (req, res) => {
    // Machine-only read endpoint. No existing mail-service token or session can authorize it.
    if (req.url==='/internal/telemetry'||req.url?.startsWith('/internal/telemetry?')) {
      res.setHeader('Cache-Control','private, no-store');
      res.setHeader('X-Content-Type-Options','nosniff');
      if(!telemetry||req.method!=='GET'||req.url!=='/internal/telemetry')return respond(res,404,'not_found');
      if(!telemetry.authorized(req.headers.authorization))return respond(res,401,'unauthorized');
      res.writeHead(200,{'Content-Type':'application/json'});return res.end(JSON.stringify(telemetry.snapshot()));
    }
    if(telemetry){
      const start=performance.now();
      // Strip arbitrary paths immediately; only exact server-defined routes are retained.
      const route=['GET /health','GET /status','POST /send','POST /send-managers-report','POST /send-managers-report-v3','GET /report-status','POST /delivery-status'].includes(req.method+' '+req.url)?req.method+' '+req.url:'';
      res.once('finish',()=>telemetry.request(route,res.statusCode,performance.now()-start));
    }
    if (req.method === 'GET' && req.url === '/health') return respond(res, 200, 'alive');
    if (!safeAuth(req)) return reject(res, 401, 'unauthorized');
    if (req.method === 'GET' && req.url === '/status') {
      return respond(res, configured ? 200 : 503, configured ? 'ready' : 'not_configured', {latest});
    }
    if (req.method === 'GET' && req.url === '/report-status') {
      return respond(res, reportConfigured ? 200 : 503, reportConfigured ? 'ready' : 'not_configured', {latest:latestReport,reportTemplate:3});
    }
    if (req.method === 'POST' && req.url === '/delivery-status') {
      // Resend's retrieval permission requires Full access; keep separate optional key here only.
      if (typeof statusApiKey !== 'string' || statusApiKey.length < 6)
        return respond(res, 503, 'lookup_not_configured');
      if (active >= MAX_IN_FLIGHT || Date.now() < nextLookupAt) return respond(res, 503, 'busy');
      if (!/^application\/json(?:;|$)/i.test(req.headers['content-type'] ?? '') || Number(req.headers['content-length'] || 0) > 4096)
        return respond(res, 400, 'receipt_unverified');
      active++;
      try {
        let size=0; const chunks=[];
        for await(const chunk of req){ size+=chunk.length; if(size>4096)return respond(res,400,'receipt_unverified');chunks.push(chunk); }
        let input;
        try{input=JSON.parse(Buffer.concat(chunks).toString('utf8'));}catch{return respond(res,400,'receipt_unverified');}
        if(!input || typeof input.messageId!=='string' || !RECEIPT.test(input.messageId) || !email(input.recipient) ||
          !noControls(input.subject) || input.subject.length>240)return respond(res,400,'receipt_unverified');
        if(Date.now()<nextLookupAt)return respond(res,503,'busy');
        nextLookupAt=Date.now()+1000;
        const upstream=await statusFetch(SEND_URL+'/'+input.messageId.toLowerCase(),{method:'GET',redirect:'error',
          signal:AbortSignal.timeout(sendTimeout),headers:{Authorization:'Bearer '+statusApiKey}});
        if(!upstream.ok){await upstream.body?.cancel().catch(()=>{});
          return respond(res,upstream.status===404?404:502,upstream.status===404?'receipt_unverified':'lookup_unavailable');}
        const receipt=await upstream.json();
        if(receipt?.object!=='email'||typeof receipt.id!=='string'||receipt.id.toLowerCase()!==input.messageId.toLowerCase()||
          receipt.subject!==input.subject||!Array.isArray(receipt.to)||receipt.to.length!==1||
          typeof receipt.to[0]!=='string'||receipt.to[0].toLowerCase()!==input.recipient.toLowerCase())
          return respond(res,404,'receipt_unverified');
        // Never return or log message body, addresses, recipient data, or other provider metadata.
        return respond(res,200,'verified',{messageId:input.messageId.toLowerCase(),deliveryStatus:deliveryState(receipt.last_event)});
      } catch {return respond(res,502,'lookup_unavailable');}
      finally{active--;}
    }
    const modern = req.url === '/send-managers-report-v3';
    const isReport = modern || req.url === '/send-managers-report';
    const record = value => {if(isReport)latestReport=value;else latest=value;return value;};
    if (req.method !== 'POST' || (!isReport && req.url !== '/send')) return reject(res, 404, 'not_found');
    if (!(isReport ? reportConfigured : configured)) return reject(res, 503, 'not_configured');
    if (active >= MAX_IN_FLIGHT) return reject(res, 503, 'busy');
    if (!/^application\/json(?:;|$)/i.test(req.headers['content-type'] ?? '')) return reject(res, 415, 'invalid_request');
    if (Number(req.headers['content-length'] || 0) > MAX_BODY) return reject(res, 413, 'invalid_request');
    active++;
    let attempted = false, measured = false;
    const observe = (outcome, dependency) => {if(!measured){measured=true;telemetry?.email(outcome,dependency);}};
    try {
      let size = 0; const chunks = [];
      for await (const chunk of req) {
        size += chunk.length;
        if (size > MAX_BODY) { reject(res, 413, 'invalid_request'); return; }
        chunks.push(chunk);
      }
      let order;
      try { order = JSON.parse(Buffer.concat(chunks).toString('utf8')); }
      catch { return reject(res, 400, 'invalid_request'); }
      if (isReport ? (!validManagersReport(order) || (modern&&!validReportV3(order.report))) : (!order || !ORDER.test(order.number ?? '') ||
          !email(order.recipient) || !email(order.replyTo) ||
          !noControls(order.subject) || order.subject.length > 240 ||
          !order.subject.endsWith('(Order #' + order.number + ')') ||
          typeof order.html !== 'string' || !order.html || order.html.length > 1_048_576 ||
          !b64(order.csv) || !b64(order.pdf) || !Buffer.from(order.pdf,'base64').subarray(0,5).equals(Buffer.from('%PDF-')))) {
        return reject(res, 400, 'invalid_request');
      }
      const payload = isReport ? managersPayload(order,from,modern) : {
        from: 'BarStock <' + from + '>',
        to: [order.recipient], reply_to: [order.replyTo], subject: order.subject,
        html: order.html, text: 'Order #' + order.number + '\nSee attached order documents.',
        attachments: [
          {filename: order.number + '-order.csv', content: order.csv},
          {filename: order.number + '-order.pdf', content: order.pdf}
        ]
      };
      attempted = true;
      const upstream = await sendFetch(SEND_URL, {
        method:'POST', redirect:'error', signal: AbortSignal.timeout(sendTimeout),
        headers:{Authorization:'Bearer ' + apiKey,'Content-Type':'application/json','Idempotency-Key':isReport ? 'barstock-managers-report/' + order.reference : 'barstock-order/' + order.number},
        body: JSON.stringify(payload)
      });
      if (!upstream.ok) {
        observe('failed',upstream.status>=500?'down':'unknown');
        // Do not return or log provider body (may contain personal information).
        await upstream.body?.cancel().catch(()=>{});
        const code = record(upstream.status >= 400 && upstream.status < 500 && upstream.status !== 409 ? 'provider_rejected' : 'provider_uncertain');
        return respond(res, 502, code, {attempted:true});
      }
      const receipt = await upstream.json();
      if (typeof receipt?.id !== 'string' || !RECEIPT.test(receipt.id)) {
        observe('failed','unknown');
        return respond(res, 502, record('provider_uncertain'), {attempted:true});
      }
      observe('accepted','up');
      record('accepted');
      return respond(res, 200, 'accepted', {attempted:true, messageId:receipt.id});
    } catch {
      const code = attempted ? 'provider_uncertain' : 'invalid_request';
      if (attempted) {record(code);observe('failed','down');}
      if (!res.headersSent) respond(res, attempted ? 502 : 400, code, {attempted});
    } finally { active--; }
  });
  server.requestTimeout = 15000;
  server.headersTimeout = 5000;
  server.keepAliveTimeout = 3000;
  return server;
}
if (process.argv[1] && import.meta.url === pathToFileURL(process.argv[1]).href) {
  const telemetry = createTelemetry(readTelemetryConfig(process.env));
  const server = createServer({telemetry,
    token:process.env.MAIL_INTERNAL_TOKEN, apiKey:process.env.RESEND_API_KEY, statusApiKey:process.env.RESEND_STATUS_API_KEY,
    from:process.env.MAIL_FROM, enabled:process.env.MAIL_SEND_ENABLED === 'true', reportEnabled:process.env.MAIL_MANAGERS_REPORT_ENABLED === 'true'
  });
  server.listen(Number(process.env.PORT || 8080), '::', () => console.log('BarStock email service listening'));
  process.once('SIGTERM', () => { server.close(()=>process.exit(0)); setTimeout(()=>process.exit(0),10000).unref(); });
}
