// Local stand-in for Folia's /api/lyric-proxy serverless function (api-ts/lyric-proxy.ts).
// Uses Folia's own shared relay tables and logic (shared/lyricRelay.mjs, shared/lyricProxyRelay.mjs), so only the
// whitelisted endpoints are relayed: QQ/KuGou lyrics, covers and anonymous lyric fallback.
import http from 'node:http';
import {
  LYRIC_FALLBACK_RELAY_USE,
  LYRIC_RELAY_CORS_HEADERS,
  lyricFallbackRelayPlatforms,
  lyricRelayOwnAnswer,
  lyricRelayResponseHeaders,
  relayLyricFallbackRequest,
} from './lyricRelay.mjs';
import { relayLyricProxyRequest } from './lyricProxyRelay.mjs';

const PORT = Number(process.env.RELAY_PORT || 3904);

function sendAnswer(res, answer) {
  try {
    Object.entries(lyricRelayResponseHeaders(answer)).forEach(([k, v]) => {
      try { res.setHeader(k, v); } catch (e) {}
    });
  } catch (e) {}
  res.statusCode = answer && answer.status ? answer.status : 502;
  const b = answer && answer.body;
  try { res.end(typeof b === 'string' ? Buffer.from(b, 'utf8') : Buffer.from(b || [])); } catch (e) { res.end(); }
}

const server = http.createServer(async (req, res) => {
  try {
    Object.entries(LYRIC_RELAY_CORS_HEADERS).forEach(([k, v]) => { try { res.setHeader(k, v); } catch (e) {} });
    if (req.method === 'OPTIONS') { res.statusCode = 200; res.end(); return; }
    const u = new URL(req.url, 'http://127.0.0.1');
    const targetUrl = u.searchParams.get('url');
    if (!targetUrl) { sendAnswer(res, lyricRelayOwnAnswer('refused', 400, 'missing url parameter')); return; }
    const fallback = u.searchParams.get('use') === LYRIC_FALLBACK_RELAY_USE;
    const method = (req.method || 'GET').toUpperCase();
    let bodyText;
    if (method !== 'GET' && method !== 'HEAD') {
      const chunks = [];
      let size = 0;
      for await (const c of req) {
        size += c.length;
        if (size > 4 * 1024 * 1024) break;
        chunks.push(c);
      }
      bodyText = Buffer.concat(chunks).toString('utf8');
    }
    const readHeader = (name) => {
      const v = req.headers[String(name).toLowerCase()];
      return Array.isArray(v) ? v.join(', ') : v;
    };
    let answer;
    if (fallback) {
      answer = await relayLyricFallbackRequest({ targetUrl, method, readHeader, body: bodyText, platforms: lyricFallbackRelayPlatforms(process.env) });
    } else {
      answer = await relayLyricProxyRequest({ targetUrl, method, readHeader, body: bodyText });
    }
    sendAnswer(res, answer);
  } catch (e) {
    try { res.statusCode = 500; res.end('relay error'); } catch (e2) {}
  }
});

server.listen(PORT, '127.0.0.1', () => console.log('[relay] lyric proxy listening on', PORT));
