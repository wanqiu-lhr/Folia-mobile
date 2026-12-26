'use strict';
/*
 * Folia Android - local music source backends.
 *
 * Starts the three Node.js API services that the Folia web build talks to, all inside this one process:
 *   KuGouMusicApi                         127.0.0.1:3902
 *   @yakult-green-tea/qq-music-api        127.0.0.1:3903
 *   @neteasecloudmusicapienhanced/api     127.0.0.1:3901
 * plus a tiny lyric/cover relay (Folia's /api/lyric-proxy) on 127.0.0.1:3904.
 * The app's loopback server reverse-proxies /kugou, /qq and /netease to these ports.
 *
 * Everything written to console (ours and the libraries') is also appended to .tmp/node.log, and each
 * service's state is written to .tmp/status.json, so the in-app diagnostics screen can show what happened
 * on the device even when there is no adb connection.
 */
const path = require('path');
const fs = require('fs');
const util = require('util');
const http = require('http');

const ROOT = __dirname;
try { process.chdir(ROOT); } catch (e) {}
const TMP = path.join(ROOT, '.tmp');
try { fs.mkdirSync(TMP, { recursive: true }); } catch (e) {}
try { const tok = path.join(TMP, 'anonymous_token'); if (!fs.existsSync(tok)) fs.writeFileSync(tok, '', 'utf-8'); } catch (e) {}

process.env.TMPDIR = TMP;
process.env.TMP = TMP;
process.env.TEMP = TMP;
process.env.HOST = '127.0.0.1';
process.env.NODE_ENV = 'production';
process.env.ENABLE_GENERAL_UNBLOCK = 'false';
process.env.QQ_DISABLE_UPDATE_CHECK = 'true';
process.env.CORS_ALLOW_ORIGIN = '*';

// Android has no writable /tmp, and node's os.tmpdir() still answered "/tmp" on device even with TMPDIR set
// (the NetEase API's util/request.js reads <tmpdir>/anonymous_token at load time and crashed with ENOENT).
// Pin os.tmpdir() to our private scratch dir and remap any literal "/tmp/..." fs path into it.
(function pinTmpDir() {
  const os = require('os');
  try { os.tmpdir = () => TMP; } catch (e) {}
  const remap = (p) => (
    typeof p === 'string' && p.startsWith('/tmp/') ? path.join(TMP, p.slice(5)) : p
  );
  const wrapArgs = (orig, self) => function () {
    const args = Array.prototype.slice.call(arguments);
    for (let i = 0; i < args.length && i < 2; i++) {
      if (typeof args[i] === 'string') args[i] = remap(args[i]);
    }
    return orig.apply(self, args);
  };
  [
    'readFileSync', 'readFile', 'writeFileSync', 'writeFile', 'appendFileSync', 'appendFile',
    'existsSync', 'accessSync', 'access', 'mkdirSync', 'mkdir', 'unlinkSync', 'unlink', 'rmSync', 'rm',
    'renameSync', 'rename', 'statSync', 'lstatSync', 'stat', 'lstat', 'readdirSync', 'readdir',
    'createReadStream', 'createWriteStream', 'openSync', 'open', 'copyFileSync', 'copyFile', 'realpathSync',
  ].forEach((name) => {
    if (typeof fs[name] !== 'function') return;
    fs[name] = wrapArgs(fs[name], fs);
  });
  try {
    const fsp = fs.promises;
    if (fsp) {
      [
        'readFile', 'writeFile', 'appendFile', 'mkdir', 'unlink', 'rm', 'rename', 'stat', 'lstat',
        'readdir', 'access', 'copyFile', 'open', 'realpath',
      ].forEach((name) => {
        if (typeof fsp[name] !== 'function') return;
        fsp[name] = wrapArgs(fsp[name], fsp);
      });
    }
  } catch (e) {}
})();

const KUGOU_PORT = 3902;
const QQ_PORT = 3903;
const NETEASE_PORT = 3901;
const RELAY_PORT = 3904;

// ---------------------------------------------------------------- log file + status file

const LOGFILE = path.join(TMP, 'node.log');
const STATUS_FILE = path.join(TMP, 'status.json');
const LOG_LIMIT = 400 * 1024;
let logBytes = 0;
try { fs.writeFileSync(LOGFILE, ''); } catch (e) {}

function appendLog(level, args) {
  if (logBytes > LOG_LIMIT) return;
  try {
    const line = new Date().toISOString() + ' [' + level + '] ' + util.format.apply(util, Array.prototype.slice.call(args)) + '\n';
    logBytes += Buffer.byteLength(line);
    fs.appendFileSync(LOGFILE, line);
  } catch (e) {}
}

const origConsole = {
  log: console.log.bind(console),
  info: console.info ? console.info.bind(console) : console.log.bind(console),
  warn: console.warn.bind(console),
  error: console.error.bind(console),
};
['log', 'info', 'warn', 'error'].forEach((k) => {
  console[k] = function () {
    appendLog(k, arguments);
    try { origConsole[k].apply(null, arguments); } catch (e) {}
  };
});

function log() {
  appendLog('nodeapp', arguments);
  try { origConsole.log.apply(null, ['[nodeapp]'].concat(Array.prototype.slice.call(arguments))); } catch (e) {}
}

process.on('uncaughtException', (e) => log('uncaughtException', (e && e.stack) || e));
process.on('unhandledRejection', (e) => log('unhandledRejection', (e && e.stack) || e));

const status = {
  startedAt: new Date().toISOString(),
  node: process.version,
  arch: process.arch,
  platform: process.platform,
  execPath: process.execPath,
  services: {},
};
function writeStatus() {
  try { fs.writeFileSync(STATUS_FILE, JSON.stringify(status, null, 1)); } catch (e) {}
}
writeStatus();
log('nodeapp starting', process.version, process.arch, 'root=' + ROOT);

function httpProbe(port, probePath, cb) {
  let done = false;
  const finish = (code, err) => { if (done) return; done = true; cb(code, err); };
  try {
    const req = http.get({ host: '127.0.0.1', port, path: probePath || '/', timeout: 5000 }, (res) => {
      res.resume();
      finish(res.statusCode, null);
    });
    req.on('timeout', () => { try { req.destroy(); } catch (e) {} finish(0, 'timeout'); });
    req.on('error', (e) => finish(0, (e && (e.code || e.message)) || 'error'));
  } catch (e) { finish(0, String((e && e.message) || e)); }
}

function boot(name, port, fn, probePath) {
  process.env.PORT = String(port);
  const svc = { port, state: 'booting' };
  status.services[name] = svc;
  writeStatus();
  try {
    fn();
    svc.state = 'booted';
    log(name, 'boot requested on port', port);
  } catch (e) {
    svc.state = 'failed';
    svc.error = String((e && e.stack) || e);
    log(name, 'boot failed:', (e && e.stack) || e);
  }
  writeStatus();
  const probe = (attempt) => {
    setTimeout(() => {
      httpProbe(port, probePath, (code, err) => {
        if (!err) { svc.state = 'listening'; svc.http = code; delete svc.probeError; }
        else { svc.probeError = err; }
        writeStatus();
        log('probe', name, 'attempt', attempt, err ? ('ERR ' + err) : ('HTTP ' + code));
        if (err && attempt < 4 && svc.state !== 'failed') probe(attempt + 1);
      });
    }, attempt === 1 ? 1200 : 2600);
  };
  probe(1);
}

boot('kugou', KUGOU_PORT, () => require(path.join(ROOT, 'node_modules', 'kugoumusicapi', 'index.js')), '/');

boot('qq', QQ_PORT, () => require('@yakult-green-tea/qq-music-api'), '/');

boot('netease', NETEASE_PORT, () => {
  const apiRoot = path.join(ROOT, 'node_modules', '@neteasecloudmusicapienhanced', 'api');
  try {
    const utilMod = require(path.join(apiRoot, 'util', 'index.js'));
    if (typeof utilMod.generateRandomChineseIP === 'function' && !global.cnIp) global.cnIp = utilMod.generateRandomChineseIP();
  } catch (e) { log('netease cnIp init failed:', (e && e.message) || e); }
  const server = require(path.join(apiRoot, 'server.js'));
  const r = server.serveNcmApi({ port: NETEASE_PORT, host: '127.0.0.1', checkVersion: false });
  if (r && typeof r.catch === 'function') r.catch((e) => log('netease serveNcmApi rejected:', (e && e.stack) || e));
  // Same warm-up the upstream app.js runs before listening (anonymous token, xeapi public key, neapi key).
  setTimeout(() => {
    try {
      const generateConfig = require(path.join(apiRoot, 'generateConfig.js'));
      Promise.resolve(generateConfig())
        .then(() => {
          status.services.netease.warmup = 'done';
          writeStatus();
          log('netease config warm-up done');
        })
        .catch((e) => {
          status.services.netease.warmup = 'failed';
          status.services.netease.warmupError = String((e && e.message) || e);
          writeStatus();
          log('netease config warm-up failed:', (e && e.stack) || e);
        });
    } catch (e) { log('netease config warm-up load failed:', (e && e.message) || e); }
  }, 150);
  return r;
}, '/login/qr/key');

boot('relay', RELAY_PORT, () => {
  process.env.FOLIA_LYRIC_FALLBACK_PLATFORMS = process.env.FOLIA_LYRIC_FALLBACK_PLATFORMS || 'qq,kugou';
  const { pathToFileURL } = require('url');
  import(pathToFileURL(path.join(ROOT, 'relay', 'relay-server.mjs')).href)
    .catch((e) => log('lyric relay failed to load:', (e && e.stack) || e));
}, '/lyric-proxy');

log('all boot requests issued');
