import http from 'node:http';
import { timingSafeEqual } from 'node:crypto';
import { pathToFileURL } from 'node:url';

const ORDER = /^BS-[0-9A-F]{8}-[0-9A-F]{4}-[0-9A-F]{4}-[0-9A-F]{4}-[0-9A-F]{12}$/;
const email = value => typeof value === 'string' && value.length <= 180 &&
  /^[^\s<>(),;"\\]+@[^\s<>(),;"\\]+\.[^\s<>(),;"\\]+$/.test(value);
const b64 = value => typeof value === 'string' && value.length > 0 &&
  value.length <= 2_100_000 && value.length % 4 === 0 && /^[A-Za-z0-9+/]+={0,2}$/.test(value);
const noControls = value => typeof value === 'string' && !/[\x00-\x1f\x7f]/.test(value);
const MAX_BODY = 5 * 1024 * 1024;
const MAX_IN_FLIGHT = 4;
const SEND_URL = 'https://api.resend.com/emails';

export function createServer({ token, apiKey, from, enabled = false, sendFetch = fetch, sendTimeout = 8000 } = {}) {
  let active = 0;
  let latest = 'none';
  const configured = enabled && typeof token === 'string' && token.length >= 32 &&
    typeof apiKey === 'string' && apiKey.length > 5 && email(from);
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
    if (req.method === 'GET' && req.url === '/health') return respond(res, 200, 'alive');
    if (!safeAuth(req)) return reject(res, 401, 'unauthorized');
    if (req.method === 'GET' && req.url === '/status') {
      return respond(res, configured ? 200 : 503, configured ? 'ready' : 'not_configured', {latest});
    }
    if (req.method !== 'POST' || req.url !== '/send') return reject(res, 404, 'not_found');
    if (!configured) return reject(res, 503, 'not_configured');
    if (active >= MAX_IN_FLIGHT) return reject(res, 503, 'busy');
    if (!/^application\/json(?:;|$)/i.test(req.headers['content-type'] ?? '')) return reject(res, 415, 'invalid_request');
    if (Number(req.headers['content-length'] || 0) > MAX_BODY) return reject(res, 413, 'invalid_request');
    active++;
    let attempted = false;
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
      if (!order || !ORDER.test(order.number ?? '') ||
          !email(order.recipient) || !email(order.replyTo) ||
          !noControls(order.subject) || order.subject.length > 240 ||
          !order.subject.endsWith('(Order #' + order.number + ')') ||
          typeof order.html !== 'string' || !order.html || order.html.length > 1_048_576 ||
          !b64(order.csv) || !b64(order.pdf) || !Buffer.from(order.pdf,'base64').subarray(0,5).equals(Buffer.from('%PDF-'))) {
        return reject(res, 400, 'invalid_request');
      }
      const payload = {
        from: 'BarStock <' + from + '>',
        to: [order.recipient], reply_to: [order.replyTo], subject: order.subject,
        html: order.html, text: 'Order #' + order.number + '\nSee attached order documents.',
        attachments: [
          {filename: order.number + '-order.csv', content: order.csv, content_type:'text/csv'},
          {filename: order.number + '-order.pdf', content: order.pdf, content_type:'application/pdf'}
        ]
      };
      attempted = true;
      const upstream = await sendFetch(SEND_URL, {
        method:'POST', redirect:'error', signal: AbortSignal.timeout(sendTimeout),
        headers:{Authorization:'Bearer ' + apiKey,'Content-Type':'application/json','Idempotency-Key':'barstock-order/' + order.number},
        body: JSON.stringify(payload)
      });
      if (!upstream.ok) {
        // Do not return or log provider body (may contain personal information).
        await upstream.body?.cancel().catch(()=>{});
        latest = upstream.status >= 400 && upstream.status < 500 && upstream.status !== 409 ? 'provider_rejected' : 'provider_uncertain';
        return respond(res, 502, latest, {attempted:true});
      }
      const receipt = await upstream.json();
      if (typeof receipt?.id !== 'string' || !receipt.id || receipt.id.length > 100) {
        latest = 'provider_uncertain';
        return respond(res, 502, latest, {attempted:true});
      }
      latest = 'accepted';
      return respond(res, 200, 'accepted', {attempted:true, messageId:receipt.id});
    } catch {
      const code = attempted ? 'provider_uncertain' : 'invalid_request';
      if (attempted) latest = code;
      if (!res.headersSent) respond(res, attempted ? 502 : 400, code, {attempted});
    } finally { active--; }
  });
  server.requestTimeout = 15000;
  server.headersTimeout = 5000;
  server.keepAliveTimeout = 3000;
  return server;
}
if (process.argv[1] && import.meta.url === pathToFileURL(process.argv[1]).href) {
  const server = createServer({
    token:process.env.MAIL_INTERNAL_TOKEN, apiKey:process.env.RESEND_API_KEY,
    from:process.env.MAIL_FROM, enabled:process.env.MAIL_SEND_ENABLED === 'true'
  });
  server.listen(Number(process.env.PORT || 8080), '::', () => console.log('BarStock email service listening'));
  process.once('SIGTERM', () => { server.close(()=>process.exit(0)); setTimeout(()=>process.exit(0),10000).unref(); });
}
