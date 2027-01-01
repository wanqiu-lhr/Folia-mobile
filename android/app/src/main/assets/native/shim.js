/*
 * Folia Android native shim.
 *
 * Injected by the app's loopback server into index.html before the web bundle runs.
 * It gives the web build the few browser capabilities it expects on a desktop browser but
 * Android WebView does not implement:
 *
 *   1. window.showDirectoryPicker()  -> a read-only directory handle over the phone storage
 *      (backed by the app's /__fs/list and /__fs/file endpoints, which read the shared storage
 *      with the "all files access" permission).
 *   2. IndexedDB handle persistence  -> handles come back as real handle objects after a reload.
 *   3. navigator.mediaSession        -> mirrored to the native foreground playback notification,
 *      and notification buttons are forwarded back to Folia's own action handlers.
 *
 * Written for Folia 0.8.4's web build. No app code is modified.
 */
(function () {
  'use strict';
  if (window.__foliaNativeShim) return;
  window.__foliaNativeShim = true;

  // Lets the web bundle's stylesheet target the APK only (see src/index.css, "Folia Android (APK)").
  try { document.documentElement.classList.add('folia-android'); } catch (e) {}

  var B = window.FoliaAndroid;
  if (!B) return;

  var LOG = function () {
    try { console.log.apply(console, ['[FoliaShim]'].concat(Array.prototype.slice.call(arguments))); } catch (e) {}
  };

  var info = {};
  try { info = JSON.parse(B.getInfo()); } catch (e) { info = {}; }
  var ROOT_NAME = info.rootName || '内部存储';

  function joinRel(base, name) {
    if (!base) return name;
    return base.replace(/\/+$/, '') + '/' + name;
  }

  function fsList(rel) {
    return fetch('/__fs/list?path=' + encodeURIComponent(rel || ''), { cache: 'no-store' }).then(function (res) {
      if (res.status === 403) throw new DOMException('Storage permission is missing', 'NotAllowedError');
      if (!res.ok) throw new DOMException('Directory could not be read: ' + rel, 'NotFoundError');
      return res.json();
    });
  }

  // -------------------------------------------------------------------- handles

  function NativeFileHandle(rel, name) {
    this.kind = 'file';
    this.name = name;
    this.__foliaNative = { rel: rel, name: name };
  }
  NativeFileHandle.prototype.queryPermission = function () { return Promise.resolve('granted'); };
  NativeFileHandle.prototype.requestPermission = function () { return Promise.resolve('granted'); };
  NativeFileHandle.prototype.isSameEntry = function (other) {
    return Promise.resolve(!!(other && other.kind === 'file' && other.__foliaNative && other.__foliaNative.rel === this.__foliaNative.rel));
  };
  NativeFileHandle.prototype.getFile = function () {
    var self = this;
    return fetch('/__fs/file?path=' + encodeURIComponent(this.__foliaNative.rel), { cache: 'no-store' }).then(function (res) {
      if (res.status === 403) throw new DOMException('Storage permission is missing', 'NotAllowedError');
      if (!res.ok) throw new DOMException('The file could not be read: ' + self.name, 'NotReadableError');
      var lm = Date.parse(res.headers.get('Last-Modified')) || Date.now();
      var type = res.headers.get('Content-Type') || 'application/octet-stream';
      return res.blob().then(function (blob) {
        return new File([blob], self.name, { type: type, lastModified: lm });
      });
    });
  };
  NativeFileHandle.prototype.createWritable = function () {
    return Promise.reject(new DOMException('Folia Android mounts the music library read-only', 'NotAllowedError'));
  };
  NativeFileHandle.prototype.remove = function () {
    return Promise.reject(new DOMException('Folia Android mounts the music library read-only', 'NotAllowedError'));
  };

  function NativeDirectoryHandle(rel, name) {
    this.kind = 'directory';
    this.name = name;
    this.__foliaNative = { rel: rel, name: name };
  }
  NativeDirectoryHandle.prototype.queryPermission = function () { return Promise.resolve('granted'); };
  NativeDirectoryHandle.prototype.requestPermission = function () { return Promise.resolve('granted'); };
  NativeDirectoryHandle.prototype.isSameEntry = function (other) {
    return Promise.resolve(!!(other && other.kind === 'directory' && other.__foliaNative && other.__foliaNative.rel === this.__foliaNative.rel));
  };
  NativeDirectoryHandle.prototype.getDirectoryHandle = function (name) {
    return Promise.resolve(new NativeDirectoryHandle(joinRel(this.__foliaNative.rel, name), name));
  };
  NativeDirectoryHandle.prototype.getFileHandle = function (name) {
    return Promise.resolve(new NativeFileHandle(joinRel(this.__foliaNative.rel, name), name));
  };
  NativeDirectoryHandle.prototype.removeEntry = function () {
    return Promise.reject(new DOMException('Folia Android mounts the music library read-only', 'NotAllowedError'));
  };
  NativeDirectoryHandle.prototype.resolve = function (possibleDescendant) {
    var self = this;
    return Promise.resolve().then(function () {
      if (!possibleDescendant || !possibleDescendant.__foliaNative) return null;
      var a = self.__foliaNative.rel;
      var b = possibleDescendant.__foliaNative.rel;
      if (b === a) return [];
      var prefix = a ? a + '/' : '';
      if (b.indexOf(prefix) !== 0) return null;
      return b.slice(prefix.length).split('/').filter(Boolean);
    });
  };
  NativeDirectoryHandle.prototype.entries = function () {
    var self = this;
    var iterator = {
      next: function () { return iterator._next(); },
      [Symbol.asyncIterator]: function () { return iterator; }
    };
    var started = false;
    var list = [];
    var index = 0;
    iterator._next = function () {
      if (!started) {
        started = true;
        return fsList(self.__foliaNative.rel).then(function (data) {
          list = data.entries || [];
          return iterator._next();
        });
      }
      if (index >= list.length) return Promise.resolve({ done: true, value: undefined });
      var e = list[index++];
      var childRel = joinRel(self.__foliaNative.rel, e.name);
      var handle = e.kind === 'directory' ? new NativeDirectoryHandle(childRel, e.name) : new NativeFileHandle(childRel, e.name);
      return Promise.resolve({ done: false, value: [e.name, handle] });
    };
    return iterator;
  };
  NativeDirectoryHandle.prototype.keys = function () {
    var it = this.entries();
    return {
      next: function () { return it.next().then(function (r) { return r.done ? r : { done: false, value: r.value[0] }; }); },
      [Symbol.asyncIterator]: function () { return this; }
    };
  };
  NativeDirectoryHandle.prototype.values = function () {
    var it = this.entries();
    return {
      next: function () { return it.next().then(function (r) { return r.done ? r : { done: false, value: r.value[1] }; }); },
      [Symbol.asyncIterator]: function () { return this; }
    };
  };
  NativeDirectoryHandle.prototype[Symbol.asyncIterator] = function () { return this.entries(); };
  // Older call sites iterate the directory as an async iterable of [name, handle] or handles; `values()` is what Folia uses.

  // -------------------------------------------------------------------- showDirectoryPicker

  var pendingPick = null;

  window.showDirectoryPicker = function () {
    return new Promise(function (resolve, reject) {
      function grant() { resolve(new NativeDirectoryHandle('', ROOT_NAME)); }
      if (B.hasStorageAccess()) { grant(); return; }
      pendingPick = { resolve: grant, reject: reject };
      try {
        B.requestStorageAccess();
      } catch (e) {
        pendingPick = null;
        reject(new DOMException('Permission request failed', 'NotAllowedError'));
      }
    });
  };

  function onPermission(granted) {
    if (!pendingPick) return;
    var p = pendingPick;
    pendingPick = null;
    if (granted) p.resolve(new NativeDirectoryHandle('', ROOT_NAME));
    else p.reject(new DOMException('The user aborted a storage permission request.', 'AbortError'));
  }

  // -------------------------------------------------------------------- IndexedDB rehydration

  function isHandleRef(v) {
    return !!(v && typeof v === 'object' && v.__foliaNative && (v.kind === 'file' || v.kind === 'directory'));
  }

  function isOpaque(v) {
    return v instanceof Blob || v instanceof ArrayBuffer || ArrayBuffer.isView(v) || v instanceof Date;
  }

  function rehydrate(value, seen, depth) {
    if (!value || typeof value !== 'object' || depth > 24 || isOpaque(value)) return value;
    if (isHandleRef(value) && !(value instanceof NativeDirectoryHandle) && !(value instanceof NativeFileHandle)) {
      var ref = value.__foliaNative;
      var name = value.name || ref.name || '';
      return value.kind === 'directory' ? new NativeDirectoryHandle(ref.rel || '', name) : new NativeFileHandle(ref.rel || '', name);
    }
    if (seen.has(value)) return value;
    seen.add(value);
    if (Array.isArray(value)) {
      for (var i = 0; i < value.length; i++) {
        var nv = rehydrate(value[i], seen, depth + 1);
        if (nv !== value[i]) value[i] = nv;
      }
      return value;
    }
    if (typeof Map !== 'undefined' && value instanceof Map) {
      value.forEach(function (val, k) {
        var nv = rehydrate(val, seen, depth + 1);
        if (nv !== val) value.set(k, nv);
      });
      return value;
    }
    if (typeof Set !== 'undefined' && value instanceof Set) return value;
    // Only walk plain-ish objects (skip DOM / native host objects)
    var proto = Object.getPrototypeOf(value);
    if (proto !== Object.prototype && proto !== null) return value;
    var keys;
    try { keys = Object.keys(value); } catch (e) { return value; }
    for (var k = 0; k < keys.length; k++) {
      var key = keys[k];
      var child;
      try { child = value[key]; } catch (e) { continue; }
      var r = rehydrate(child, seen, depth + 1);
      if (r !== child) {
        try { value[key] = r; } catch (e) {}
      }
    }
    return value;
  }

  function tryPatchIdb() {
    if (typeof IDBRequest === 'undefined') return;
    try {
      var desc = Object.getOwnPropertyDescriptor(IDBRequest.prototype, 'result');
      if (desc && desc.get && desc.configurable !== false) {
        Object.defineProperty(IDBRequest.prototype, 'result', {
          configurable: true,
          enumerable: desc.enumerable,
          get: function () {
            var raw = desc.get.call(this);
            if (!raw || typeof raw !== 'object') return raw;
            try { return rehydrate(raw, new Set(), 0); } catch (e) { return raw; }
          }
        });
        LOG('IDBRequest.result patched');
        return;
      }
    } catch (e) {
      LOG('IDBRequest patch failed', e);
    }
    // Fallback: wrap the request objects returned by object stores / indexes in a Proxy.
    try {
      function wrapRequest(req) {
        return new Proxy(req, {
          get: function (target, prop, receiver) {
            var v = Reflect.get(target, prop, target);
            if (prop === 'result' && v && typeof v === 'object') {
              try { return rehydrate(v, new Set(), 0); } catch (e) { return v; }
            }
            if (typeof v === 'function') return v.bind(target);
            return v;
          },
          set: function (target, prop, val) {
            try { target[prop] = val; return true; } catch (e) { return true; }
          }
        });
      }
      ['get', 'getAll', 'getAllKeys', 'openCursor', 'openKeyCursor'].forEach(function (m) {
        var proto = IDBObjectStore.prototype;
        var orig = proto[m];
        if (typeof orig === 'function') {
          proto[m] = function () { return wrapRequest(orig.apply(this, arguments)); };
        }
      });
      LOG('IDB request proxy installed');
    } catch (e2) {
      LOG('IDB proxy failed', e2);
    }
  }
  tryPatchIdb();

  // -------------------------------------------------------------------- MediaSession bridge

  var mediaHandlers = {};
  var lastMetadata = null;
  var lastState = 'none';
  var lastPosition = null;
  var artCache = {};
  var artPending = {};
  var mediaPlaying = false;
  var mediaEventSeen = false;
  var mediaEls = [];
  var mediaLog = [];
  var lastPubSig = '';
  var logMetadataSet = function (v) {
    try {
      var art = (v && v.artwork && v.artwork.length) ? String((v.artwork[0] && v.artwork[0].src) || '').slice(0, 90) : 'none';
      mlog('set metadata title=' + ((v && v.title) || '(null)') + ' artist=' + ((v && v.artist) || '') + ' art=' + art);
    } catch (e) {}
  };

  function mlog(msg) {
    try {
      var d = new Date();
      var ms = String(d.getMilliseconds());
      while (ms.length < 3) ms = '0' + ms;
      var ts = d.toTimeString().slice(0, 8) + '.' + ms;
      mediaLog.push(ts + ' ' + msg);
      if (mediaLog.length > 80) mediaLog.shift();
    } catch (e) {}
  }
  window.__foliaMediaLog = mediaLog;

  function isMediaElement(t) {
    return !!t && typeof t === 'object' && typeof t.pause === 'function' && typeof t.play === 'function'
      && (t.tagName === 'AUDIO' || t.tagName === 'VIDEO');
  }

  // Track every media element that is actually used for playback, including detached `new Audio()`
  // elements (document-level listeners never see those). play()/pause() on HTMLMediaElement and the
  // element's own events feed refreshMediaPlaying().
  function attachMediaElement(el) {
    if (!el || el.__foliaMediaTracked) return;
    try {
      el.__foliaMediaTracked = true;
      mediaEls.push(el);
      ['play', 'playing', 'pause', 'ended', 'emptied', 'abort'].forEach(function (ev) {
        try { el.addEventListener(ev, function () { refreshMediaPlaying(el); }, false); } catch (e) {}
      });
      mlog('track ' + el.tagName + ' src=' + String(el.currentSrc || el.src || '').slice(0, 100));
    } catch (e) {}
  }

  // Folia publishes navigator.mediaSession.playbackState = 'none' while its in-app now-playing stage is open
  // (the page where most playback happens) and only writes 'playing'/'paused' on other pages
  // (useMediaSessionBridge). Android capsules (Honor 灵动胶囊, vivo 原子岛, ...) only pop up for a session
  // whose PlaybackState is STATE_PLAYING, so when the page reports 'none' / nothing we follow the real
  // media element state instead.
  function refreshMediaPlaying(target) {
    try {
      if (isMediaElement(target)) attachMediaElement(target);
      var any = false;
      var states = [];
      for (var i = 0; i < mediaEls.length; i++) {
        var el = mediaEls[i];
        if (!el) continue;
        if (!el.paused && !el.ended) any = true;
        states.push((el.tagName || '?') + (el.paused ? ':pause' : ':play') + (el.ended ? ':ended' : '') + '/rs' + el.readyState);
      }
      mediaEventSeen = true;
      mlog('refresh -> playing=' + any + ' [' + states.join(' ') + ']');
      if (any !== mediaPlaying) {
        mediaPlaying = any;
        publishMedia();
      }
    } catch (e) { mlog('refresh err ' + e); }
  }

  try {
    var HME = window.HTMLMediaElement;
    if (HME && HME.prototype && HME.prototype.play) {
      var origMediaPlay = HME.prototype.play;
      HME.prototype.play = function () {
        try { attachMediaElement(this); } catch (e) {}
        var p = origMediaPlay.apply(this, arguments);
        try { refreshMediaPlaying(this); } catch (e) {}
        return p;
      };
      var origMediaPause = HME.prototype.pause;
      HME.prototype.pause = function () {
        var r = origMediaPause.apply(this, arguments);
        try { refreshMediaPlaying(this); } catch (e) {}
        return r;
      };
    }
    var existingMedia = document.querySelectorAll('audio,video');
    for (var emi = 0; emi < existingMedia.length; emi++) attachMediaElement(existingMedia[emi]);
  } catch (e) { mlog('media hook err ' + e); }

  function computePlaying(m) {
    if (!m || !m.title) return false;
    if (lastState === 'playing') return true;
    if (lastState === 'paused') return false;
    if (mediaEventSeen) return mediaPlaying;
    return true;
  }

  function pickArtwork(m) {
    var art = m && m.artwork;
    if (!art) return '';
    if (typeof art === 'string') return art;
    for (var i = 0; i < art.length; i++) {
      if (art[i] && art[i].src) return String(art[i].src);
    }
    return '';
  }

  function fetchArtAsDataUrl(src) {
    if (artCache[src] || artPending[src]) return;
    artPending[src] = true;
    try {
      fetch(src).then(function (r) { return r.blob(); }).then(function (b) {
        var fr = new FileReader();
        fr.onload = function () {
          artCache[src] = String(fr.result || '');
          delete artPending[src];
          // Republish only when the media session still points at this artwork.
          if (pickArtwork(lastMetadata) === src) publishMedia();
        };
        fr.onerror = function () { delete artPending[src]; };
        fr.readAsDataURL(b);
      }).catch(function () { delete artPending[src]; });
    } catch (e) { delete artPending[src]; }
  }

  function publishMedia() {
    var m = lastMetadata;
    var rawArt = pickArtwork(m);
    var artworkUrl = '';
    var artworkData = '';
    if (rawArt.indexOf('data:') === 0) {
      artworkData = rawArt;
    } else if (rawArt.indexOf('blob:') === 0) {
      if (artCache[rawArt]) artworkData = artCache[rawArt];
      else fetchArtAsDataUrl(rawArt);
    } else if (/^https?:/i.test(rawArt)) {
      // Downloaded natively (no CORS involved) by the Android side.
      artworkUrl = rawArt;
    }
    var pos = lastPosition || {};
    var playing = computePlaying(m);
    var payload = {
      title: (m && m.title) || '',
      artist: (m && m.artist) || '',
      album: (m && m.album) || '',
      playing: playing,
      artworkUrl: artworkUrl,
      artworkData: artworkData,
      durationMs: Math.round((Number(pos.duration) || 0) * 1000),
      positionMs: Math.round((Number(pos.position) || 0) * 1000),
      playbackRate: Number(pos.playbackRate) > 0 ? Number(pos.playbackRate) : 1
    };
    try {
      window.__foliaMediaDiag = {
        playing: playing, lastState: lastState, mediaPlaying: mediaPlaying, mediaEventSeen: mediaEventSeen,
        title: payload.title, artist: payload.artist, durationMs: payload.durationMs, positionMs: payload.positionMs,
        artwork: payload.artworkUrl ? 'url' : (payload.artworkData ? 'data' : 'none'), at: Date.now()
      };
    } catch (e) {}
    var payloadJson = '';
    try { payloadJson = JSON.stringify(payload); } catch (e) { mlog('stringify err ' + e); }
    var sig = (payload.title || '') + '|' + playing + '|' + (payload.artworkUrl ? 'u' : payload.artworkData ? 'd' : '-') + '|' + Math.round(payload.durationMs);
    if (sig !== lastPubSig) {
      lastPubSig = sig;
      mlog('publish ' + sig + ' lastState=' + lastState + ' mediaPlaying=' + mediaPlaying + ' jsonLen=' + payloadJson.length);
    }
    try { B.updateMediaSession(payloadJson); } catch (e) { mlog('native updateMediaSession THREW ' + e); }
    try { B.setPlaying(playing); } catch (e) { mlog('native setPlaying THREW ' + e); }
  }

  try {
    var MS = window.MediaSession;
    var mediaPatch = { mediaSession: !!MS, metadata: false, playbackState: false, position: false, actionHandler: false };
    if (MS && MS.prototype) {
      // Desktop Chrome / Electron: patch the native accessors so every assignment also reaches the bridge.
      var md = Object.getOwnPropertyDescriptor(MS.prototype, 'metadata');
      if (md && md.set && md.configurable !== false) {
        Object.defineProperty(MS.prototype, 'metadata', {
          configurable: true,
          enumerable: md.enumerable,
          get: md.get,
          set: function (v) {
            md.set.call(this, v);
            lastMetadata = v;
            logMetadataSet(v);
            publishMedia();
          }
        });
        mediaPatch.metadata = true;
      }
      var pd = Object.getOwnPropertyDescriptor(MS.prototype, 'playbackState');
      if (pd && pd.set && pd.configurable !== false) {
        Object.defineProperty(MS.prototype, 'playbackState', {
          configurable: true,
          enumerable: pd.enumerable,
          get: pd.get,
          set: function (v) { pd.set.call(this, v); lastState = v; mlog('set playbackState=' + v); publishMedia(); }
        });
        mediaPatch.playbackState = true;
      }
      var origSetPositionState = MS.prototype.setPositionState;
      if (typeof origSetPositionState === 'function') {
        MS.prototype.setPositionState = function (state) {
          lastPosition = state || null;
          var ret = origSetPositionState.apply(this, arguments);
          publishMedia();
          return ret;
        };
        mediaPatch.position = true;
      }
      var origSetHandler = MS.prototype.setActionHandler;
      if (typeof origSetHandler === 'function') {
        MS.prototype.setActionHandler = function (action, fn) {
          if (fn) mediaHandlers[action] = fn; else delete mediaHandlers[action];
          mlog('actionHandler ' + action + ' -> ' + (fn ? 'bound' : 'cleared'));
          try { return origSetHandler.call(this, action, fn); } catch (e) { return undefined; }
        };
        mediaPatch.actionHandler = true;
      }
      logMetadataSet = function (v) {
        try {
          var art = (v && v.artwork && v.artwork.length) ? String((v.artwork[0] && v.artwork[0].src) || '').slice(0, 90) : 'none';
          mlog('set metadata title=' + ((v && v.title) || '(null)') + ' artist=' + ((v && v.artist) || '') + ' art=' + art);
        } catch (e) {}
      };
    } else {
      // Android WebView does not expose the Media Session API to pages (window.MediaSession is undefined,
      // and without the API Folia's own bridge - which starts with `if (!('mediaSession' in navigator)) return`
      // - never publishes metadata or playback state at all). Install a small polyfill: its setters feed the
      // same lastMetadata / lastState / lastPosition variables and publishMedia() used above.
      if (!window.MediaMetadata) {
        window.MediaMetadata = function MediaMetadata(init) {
          init = init || {};
          this.title = init.title || '';
          this.artist = init.artist || '';
          this.album = init.album || '';
          this.artwork = Array.isArray(init.artwork) ? init.artwork.slice() : [];
        };
      }
      var PolySession = function PolyMediaSession() {
        this._metadata = null;
        this._playbackState = 'none';
      };
      Object.defineProperty(PolySession.prototype, 'metadata', {
        configurable: true,
        enumerable: true,
        get: function () { return this._metadata; },
        set: function (v) {
          this._metadata = v || null;
          lastMetadata = this._metadata;
          logMetadataSet(v);
          publishMedia();
        }
      });
      Object.defineProperty(PolySession.prototype, 'playbackState', {
        configurable: true,
        enumerable: true,
        get: function () { return this._playbackState; },
        set: function (v) {
          this._playbackState = v || 'none';
          lastState = this._playbackState;
          mlog('set playbackState=' + lastState);
          publishMedia();
        }
      });
      PolySession.prototype.setPositionState = function (state) {
        lastPosition = state || null;
        publishMedia();
      };
      PolySession.prototype.setActionHandler = function (action, fn) {
        if (fn) mediaHandlers[action] = fn; else delete mediaHandlers[action];
        mlog('actionHandler ' + action + ' -> ' + (fn ? 'bound' : 'cleared'));
      };
      PolySession.prototype.setCameraActive = function () {};
      PolySession.prototype.setMicrophoneActive = function () {};
      var msInstance = new PolySession();
      var existingMs = null;
      try { existingMs = navigator.mediaSession || null; } catch (e) {}
      var target = existingMs || msInstance;
      if (existingMs) {
        // Rare: the instance exists without the constructor global - try to shadow the props on it.
        try {
          Object.defineProperty(existingMs, 'metadata', {
            configurable: true,
            get: function () { return this._metadata || null; },
            set: function (v) { this._metadata = v || null; lastMetadata = this._metadata; logMetadataSet(v); publishMedia(); }
          });
          Object.defineProperty(existingMs, 'playbackState', {
            configurable: true,
            get: function () { return this._playbackState || 'none'; },
            set: function (v) { this._playbackState = v || 'none'; lastState = this._playbackState; mlog('set playbackState=' + lastState); publishMedia(); }
          });
          existingMs.setPositionState = PolySession.prototype.setPositionState;
          existingMs.setActionHandler = PolySession.prototype.setActionHandler;
          mediaPatch.instancePatched = true;
        } catch (e) { mediaPatch.instancePatched = 'failed: ' + e; }
      } else {
        try {
          Object.defineProperty(navigator, 'mediaSession', {
            configurable: true,
            enumerable: false,
            get: function () { return msInstance; }
          });
        } catch (e) {
          try { navigator.mediaSession = msInstance; } catch (e2) {}
        }
      }
      if (!window.MediaSession) window.MediaSession = PolySession;
      mediaPatch.mediaSession = true;
      mediaPatch.metadata = true;
      mediaPatch.playbackState = true;
      mediaPatch.position = true;
      mediaPatch.actionHandler = true;
      mediaPatch.polyfill = true;
      // Let the page (and our diagnostics) know the real API surface was missing.
      try { window.__foliaMediaSessionPolyfill = true; } catch (e) {}
    }
    mlog('patched ' + JSON.stringify(mediaPatch));
  } catch (e) { mlog('patch err ' + e); }

  function onMediaAction(kind) {
    var h = mediaHandlers;
    try { mlog('onMediaAction ' + kind + ' lastState=' + lastState + ' hasHandlers=' + Object.keys(h).join(',')); } catch (e) {}
    function fire(action) {
      var fn = h[action];
      if (typeof fn === 'function') {
        try { var r = fn({ action: action }); if (r && r.catch) r.catch(function () {}); } catch (e) { LOG('media handler error', e); }
        return true;
      }
      return false;
    }
    try {
      if (kind === 'next') fire('nexttrack');
      else if (kind === 'prev') fire('previoustrack');
      else if (kind === 'play') fire('play');
      else if (kind === 'pause') fire('pause');
      else if (kind === 'playpause') {
        if (lastState === 'playing') { if (!fire('pause')) fire('play'); }
        else { if (!fire('play')) fire('pause'); }
      }
    } catch (e) { LOG('onMediaAction failed', e); }
  }

  // -------------------------------------------------------------------- expose

  window.__foliaNative = {
    onPermission: onPermission,
    onMediaAction: onMediaAction,
    version: info.version || '',
    info: info
  };

  LOG('shim ready', info.version || '');
})();

/* ---------------------------------------------------------------------------
 * In-app diagnostics (added in 0.8.4-android.6).
 *
 * Captures JS errors, console.error/warn and every API request made to the
 * on-device source backends (/netease, /qq, /kugou, /api/*), and adds a small
 * "诊断" tab on the right edge. Tapping it opens a report with:
 *   - device / WebView info
 *   - the native Node runtime state and the bundled backends' own log files
 *   - the loopback proxy's request log
 *   - live probes of the backend endpoints, run on the spot
 * The report can be copied with one button and sent back for troubleshooting.
 * ------------------------------------------------------------------------- */
(function () {
  'use strict';
  if (window.__foliaDiagInstalled) return;
  window.__foliaDiagInstalled = true;

  var RING_MAX = 180;
  var ring = [];
  var pendingSend = [];
  var flushTimer = null;
  var origFetch = window.fetch ? window.fetch.bind(window) : null;
  var overlay = null, reportEl = null, tabEl = null, busy = false, lastReport = '';

  function pad(n, w) { n = String(n); while (n.length < (w || 2)) n = '0' + n; return n; }
  function stamp() {
    var d = new Date();
    return pad(d.getHours()) + ':' + pad(d.getMinutes()) + ':' + pad(d.getSeconds()) + '.' + pad(d.getMilliseconds(), 3);
  }

  function brief(a) {
    if (typeof a === 'string') return a;
    if (a instanceof Error) return String((a.stack || a.message || a)).split('\n').slice(0, 3).join(' | ');
    try { return JSON.stringify(a); } catch (e) { return String(a); }
  }

  function record(kind, text, toNative) {
    var line = stamp() + ' [' + kind + '] ' + text;
    ring.push(line);
    while (ring.length > RING_MAX) ring.shift();
    if (toNative) {
      pendingSend.push(line);
      if (!flushTimer) flushTimer = setTimeout(flushNative, 1500);
    }
  }

  function flushNative() {
    flushTimer = null;
    if (!pendingSend.length) return;
    var body = pendingSend.splice(0, pendingSend.length).join('\n');
    if (body.length > 60000) body = body.slice(body.length - 60000);
    try {
      if (origFetch) origFetch('/__diag/js', { method: 'POST', headers: { 'Content-Type': 'text/plain' }, body: body }).catch(function () {});
    } catch (e) {}
  }

  // ---- error capture ----
  try {
    window.addEventListener('error', function (e) {
      try {
        var msg = (e && e.message) || 'error';
        var where = (e && e.filename ? ' @' + String(e.filename).split('/').pop() + ':' + e.lineno : '');
        record('js-error', msg + where, true);
      } catch (x) {}
    }, true);
    window.addEventListener('unhandledrejection', function (e) {
      try {
        var r = e && e.reason;
        record('unhandled', String(r && (r.stack || r.message) ? (r.stack || r.message) : r).slice(0, 600), true);
      } catch (x) {}
    });
  } catch (e) {}

  // ---- console capture ----
  ['error', 'warn'].forEach(function (k) {
    try {
      var orig = console[k] ? console[k].bind(console) : function () {};
      console[k] = function () {
        try {
          var args = Array.prototype.slice.call(arguments).map(brief).join(' ');
          record('console.' + k, args.slice(0, 500), k === 'error');
        } catch (x) {}
        orig.apply(null, arguments);
      };
    } catch (e) {}
  });

  // ---- fetch capture for backend routes ----
  if (origFetch) {
    window.fetch = function (input, init) {
      var url = '';
      try { url = typeof input === 'string' ? input : (input && input.url) || String(input); } catch (e) {}
      if (url.indexOf('/__diag/') === 0 || url.indexOf('/__fs/') === 0) return origFetch(input, init);
      var watch = /^(\/|https?:\/\/127\.0\.0\.1:\d+\/)(netease|qq|kugou|api\/|register)/.test(url);
      if (!watch) return origFetch(input, init);
      var method = (init && init.method) || 'GET';
      var started = Date.now();
      var p;
      try { p = origFetch(input, init); } catch (e) {
        record('net', method + ' ' + url.slice(0, 180) + ' -> THROW ' + brief(e), true);
        throw e;
      }
      return p.then(function (res) {
        var ms = Date.now() - started;
        var line = method + ' ' + url.slice(0, 220) + ' -> ' + res.status + ' ' + ms + 'ms';
        if (res.status >= 400 || ms > 4000) record('net', line, true);
        else { ring.push(stamp() + ' [net] ' + line); while (ring.length > RING_MAX) ring.shift(); }
        return res;
      }, function (err) {
        var ms = Date.now() - started;
        record('net', method + ' ' + url.slice(0, 220) + ' -> FAIL ' + ms + 'ms ' + brief(err), true);
        throw err;
      });
    };
  }

  // ---- UI ----
  function ensureStyle() {
    if (document.getElementById('__fdiag-style')) return;
    var style = document.createElement('style');
    style.id = '__fdiag-style';
    style.textContent =
      '#__fdiag-tab{position:fixed;right:0;top:50%;transform:translateY(-50%);z-index:2147483000;width:24px;padding:9px 0;' +
      'border-radius:10px 0 0 10px;background:rgba(22,22,26,.82);color:#e6e6e6;font:12px/1.1 sans-serif;text-align:center;' +
      'writing-mode:vertical-rl;letter-spacing:2px;cursor:pointer;user-select:none;-webkit-user-select:none;opacity:.4;' +
      'box-shadow:0 2px 8px rgba(0,0,0,.4);touch-action:none;}' +
      '#__fdiag-mask{position:fixed;left:0;top:0;right:0;bottom:0;z-index:2147483001;background:rgba(0,0,0,.72);display:flex;align-items:center;justify-content:center;}' +
      '#__fdiag-panel{width:min(780px,94vw);height:88vh;display:flex;flex-direction:column;background:#111114;border:1px solid #2c2c33;border-radius:12px;overflow:hidden;box-shadow:0 10px 40px rgba(0,0,0,.6);}' +
      '#__fdiag-head{display:flex;align-items:center;gap:8px;padding:10px 12px;border-bottom:1px solid #2c2c33;color:#f0f0f0;font:600 14px sans-serif;flex:0 0 auto;}' +
      '#__fdiag-head .sp{flex:1;}' +
      '#__fdiag-head button{background:#24242b;color:#e8e8e8;border:1px solid #3a3a44;border-radius:8px;padding:6px 10px;font:12px sans-serif;cursor:pointer;}' +
      '#__fdiag-head button:active{background:#32323c;}' +
      '#__fdiag-pre{flex:1 1 auto;margin:0;padding:10px 12px;overflow:auto;white-space:pre-wrap;word-break:break-all;color:#d6d6da;' +
      'font:11px/1.45 ui-monospace,Menlo,Consolas,monospace;-webkit-user-select:text;user-select:text;background:#0c0c0f;}' +
      '#__fdiag-toast{position:fixed;left:50%;bottom:8%;transform:translateX(-50%);z-index:2147483002;background:rgba(30,30,36,.95);color:#fff;' +
      'padding:8px 14px;border-radius:8px;font:13px sans-serif;display:none;max-width:80vw;text-align:center;}';
    try { (document.head || document.documentElement).appendChild(style); } catch (e) {}
  }

  function stop(e) { try { e.stopPropagation(); } catch (x) {} }

  function showToast(msg) {
    try {
      var t = document.getElementById('__fdiag-toast');
      if (!t) {
        t = document.createElement('div');
        t.id = '__fdiag-toast';
        (document.body || document.documentElement).appendChild(t);
      }
      t.textContent = msg;
      t.style.display = 'block';
      clearTimeout(showToast._timer);
      showToast._timer = setTimeout(function () { t.style.display = 'none'; }, 2600);
    } catch (e) {}
  }

  // The floating "诊断" tab moved into Settings (0.8.4-android.12): a small pill button is injected into the
  // settings window's header whenever that dialog is on screen (it is re-added if React re-renders the header).
  function addDiagButtonToSettings() {
    try {
      var headerParent = document.querySelector('[data-ponder-page-scope="settings-page"] .st-window header');
      if (!headerParent) return;
      var row = headerParent.firstElementChild;
      if (!row || row.querySelector('#__fdiag-settings-btn')) return;
      var btn = document.createElement('button');
      btn.id = '__fdiag-settings-btn';
      btn.type = 'button';
      btn.textContent = '诊断';
      btn.title = '打开应用诊断报告';
      btn.style.cssText = 'flex:0 0 auto;background:#24242b;color:#e8e8e8;border:1px solid #3a3a44;border-radius:8px;' +
        'padding:5px 10px;font:12px/1.2 sans-serif;cursor:pointer;margin-left:4px;touch-action:manipulation;';
      ['pointerdown', 'pointerup', 'touchstart', 'touchend', 'mousedown', 'mouseup', 'click'].forEach(function (t) {
        btn.addEventListener(t, stop, false);
      });
      btn.addEventListener('click', function (e) { stop(e); openOverlay(); }, false);
      // Put it before the trailing close button when there is one, otherwise at the end of the title row.
      var closeBtn = row.lastElementChild && row.lastElementChild.tagName === 'BUTTON' ? row.lastElementChild : null;
      if (closeBtn) row.insertBefore(btn, closeBtn); else row.appendChild(btn);
    } catch (e) {}
  }

  function ensureUi() {
    if (ensureUi._installed) return;
    if (!document.body) return;
    ensureUi._installed = true;
    ensureStyle();
    addDiagButtonToSettings();
    try {
      var obs = new MutationObserver(function () {
        if (ensureUi._pending) return;
        ensureUi._pending = true;
        setTimeout(function () { ensureUi._pending = false; addDiagButtonToSettings(); }, 120);
      });
      obs.observe(document.body, { childList: true, subtree: true });
    } catch (e) {}
    // Fallback poll (cheap) in case a dialog mounts without body-level mutations we see.
    setInterval(addDiagButtonToSettings, 1500);
  }

  function fmtJson(o) {
    try { return JSON.stringify(o, null, 1); } catch (e) { return String(o); }
  }

  function probe(url, timeoutMs) {
    return new Promise(function (resolve) {
      if (!origFetch) { resolve({ ok: false, ms: 0, error: 'no fetch' }); return; }
      var started = Date.now();
      var ctrl = null;
      try { ctrl = new AbortController(); } catch (e) {}
      var done = false;
      var timer = setTimeout(function () {
        if (done) return; done = true;
        try { ctrl && ctrl.abort(); } catch (e) {}
        resolve({ ok: false, ms: Date.now() - started, error: 'timeout' });
      }, timeoutMs || 10000);
      var opts = { cache: 'no-store' };
      if (ctrl) opts.signal = ctrl.signal;
      try {
        origFetch(url, opts).then(function (res) {
          return res.text().then(function (t) {
            if (done) return; done = true;
            clearTimeout(timer);
            resolve({ ok: true, status: res.status, ct: res.headers.get('content-type') || '', ms: Date.now() - started, body: String(t || '').slice(0, 240) });
          });
        }).catch(function (err) {
          if (done) return; done = true;
          clearTimeout(timer);
          resolve({ ok: false, ms: Date.now() - started, error: brief(err) });
        });
      } catch (e) {
        done = true; clearTimeout(timer);
        resolve({ ok: false, ms: Date.now() - started, error: brief(e) });
      }
    });
  }

  async function buildReport() {
    var lines = [];
    lines.push('== Folia Android 诊断报告 ==');
    lines.push('time: ' + new Date().toString());
    var info = {};
    try { info = JSON.parse(window.FoliaAndroid.getInfo()); } catch (e) {}
    lines.push('app: ' + (info.version || '?') + '  sdk: ' + (info.sdk || '?') + '  model: ' + (info.model || '?') +
      '  abi: ' + (info.abi || '?') + '  pageSize: ' + (info.pageSize || '?') + '  storageAccess: ' + info.storageAccess);
    lines.push('origin: ' + location.origin + '  size: ' + window.innerWidth + 'x' + window.innerHeight + '  dpr: ' + window.devicePixelRatio);
    try {
      if (window.FoliaAndroid && typeof window.FoliaAndroid.isIgnoringBatteryOptimizations === 'function') {
        lines.push('batteryOptimization: ignoring=' + window.FoliaAndroid.isIgnoringBatteryOptimizations());
      }
    } catch (e) {}
    lines.push('ua: ' + navigator.userAgent);
    lines.push('');

    lines.push('== 原生诊断 (/__diag/logs) ==');
    var diag = null;
    try {
      if (origFetch) {
        var r = await origFetch('/__diag/logs', { cache: 'no-store' });
        diag = await r.json();
      }
    } catch (e) { lines.push('fetch /__diag/logs failed: ' + brief(e)); }
    if (diag) {
      lines.push('-- node runtime --');
      lines.push(fmtJson(diag.node));
      lines.push('-- .tmp/status.json --');
      lines.push(diag.statusRaw || '(none)');
      lines.push('-- .tmp/node.log (tail) --');
      lines.push(diag.nodeLog || '(none)');
      lines.push('-- proxy log (recent) --');
      lines.push((diag.proxyLog || []).slice(-70).join('\n') || '(none)');
      lines.push('-- js log received by native (recent) --');
      lines.push((diag.jsLog || []).slice(-50).join('\n') || '(none)');
    }
    lines.push('');

    lines.push('== 媒体会话 / 灵动胶囊 ==');
    try {
      var media = null;
      if (window.FoliaAndroid && typeof window.FoliaAndroid.getMediaSessionState === 'function') {
        media = JSON.parse(window.FoliaAndroid.getMediaSessionState());
      }
      if (media) {
        lines.push(fmtJson(media));
      } else if (diag && diag.mediaSession) {
        lines.push(fmtJson(diag.mediaSession));
      } else {
        lines.push('(unavailable)');
      }
      try { lines.push('page media: ' + fmtJson(window.__foliaMediaDiag || null)); } catch (e2) {}
      try {
        var mlogArr = window.__foliaMediaLog || [];
        lines.push('media bridge events (last ' + Math.min(70, mlogArr.length) + ' of ' + mlogArr.length + '):');
        for (var ml = Math.max(0, mlogArr.length - 70); ml < mlogArr.length; ml++) lines.push('  ' + mlogArr[ml]);
      } catch (e3) {}
    } catch (e) { lines.push('media session state failed: ' + brief(e)); }
    lines.push('');

    lines.push('== 实时探测（点击诊断时现场请求） ==');
    var probes = [
      ['GET /netease/', '/netease/'],
      ['GET /netease/login/qr/key', '/netease/login/qr/key?timestamp=' + Date.now()],
      ['GET /netease/login/status', '/netease/login/status?timestamp=' + Date.now()],
      ['GET /qq/', '/qq/'],
      ['GET /kugou/', '/kugou/'],
      ['GET /api/lyric-proxy (no url)', '/api/lyric-proxy']
    ];
    for (var i = 0; i < probes.length; i++) {
      var pr = await probe(probes[i][1], 10000);
      lines.push(probes[i][0] + ' => ' + (pr.ok
        ? ('HTTP ' + pr.status + ' ' + pr.ms + 'ms ct=' + pr.ct + ' body=' + String(pr.body).replace(/\s+/g, ' '))
        : ('FAIL ' + pr.ms + 'ms ' + pr.error)));
    }
    lines.push('');

    lines.push('== 页面内最近日志（JS 侧，含所有后端的 API 调用） ==');
    lines.push(ring.slice(-120).join('\n') || '(none)');
    return lines.join('\n');
  }

  function refreshReport() {
    if (busy || !reportEl) return;
    busy = true;
    reportEl.textContent = '正在采集…';
    buildReport().then(function (text) {
      lastReport = text;
      if (reportEl) { reportEl.textContent = text; reportEl.scrollTop = 0; }
      busy = false;
    }, function (err) {
      if (reportEl) reportEl.textContent = '诊断失败: ' + brief(err);
      busy = false;
    });
  }

  function closeOverlay() {
    try { if (overlay && overlay.parentNode) overlay.parentNode.removeChild(overlay); } catch (e) {}
    overlay = null; reportEl = null;
  }

  function copyReport() {
    var text = lastReport || (reportEl && reportEl.textContent) || '';
    function fallback() {
      try {
        var ta = document.createElement('textarea');
        ta.value = text;
        ta.style.cssText = 'position:fixed;left:-9999px;top:0;opacity:0;';
        document.body.appendChild(ta);
        ta.focus(); ta.select();
        var ok = document.execCommand('copy');
        document.body.removeChild(ta);
        showToast(ok ? '诊断报告已复制，粘贴发给开发者即可' : '复制失败：请长按文字手动选择复制');
      } catch (e) { showToast('复制失败：请长按文字手动选择复制'); }
    }
    try {
      if (navigator.clipboard && navigator.clipboard.writeText) {
        navigator.clipboard.writeText(text).then(function () { showToast('诊断报告已复制'); }, fallback);
      } else fallback();
    } catch (e) { fallback(); }
  }

  function openOverlay() {
    if (overlay || !document.body) return;
    ensureStyle();
    try {
      overlay = document.createElement('div');
      overlay.id = '__fdiag-mask';
      var panel = document.createElement('div');
      panel.id = '__fdiag-panel';
      var head = document.createElement('div');
      head.id = '__fdiag-head';
      var title = document.createElement('div');
      title.textContent = 'Folia 诊断';
      var sp = document.createElement('div'); sp.className = 'sp';
      var btnRefresh = document.createElement('button'); btnRefresh.textContent = '重新检测';
      var btnCopy = document.createElement('button'); btnCopy.textContent = '复制报告';
      var btnClose = document.createElement('button'); btnClose.textContent = '关闭';
      head.appendChild(title); head.appendChild(sp);
      try {
        if (window.FoliaAndroid && typeof window.FoliaAndroid.testMediaSession === 'function') {
          var btnTest = document.createElement('button'); btnTest.textContent = '测试胶囊';
          btnTest.addEventListener('click', function (e) {
            stop(e);
            try {
              window.FoliaAndroid.testMediaSession();
              showToast('已发送测试媒体（20 秒），请看屏幕顶部/挖孔处的灵动胶囊');
              setTimeout(refreshReport, 1800);
            } catch (x) { showToast('测试失败: ' + brief(x)); }
          }, false);
          head.appendChild(btnTest);
        }
      } catch (x) {}
      head.appendChild(btnRefresh); head.appendChild(btnCopy); head.appendChild(btnClose);
      reportEl = document.createElement('pre');
      reportEl.id = '__fdiag-pre';
      reportEl.textContent = '正在采集…';
      panel.appendChild(head); panel.appendChild(reportEl);
      overlay.appendChild(panel);
      ['pointerdown', 'pointerup', 'touchstart', 'touchend', 'mousedown', 'mouseup', 'click'].forEach(function (t) {
        panel.addEventListener(t, stop, false);
      });
      overlay.addEventListener('click', function (e) { stop(e); if (e.target === overlay) closeOverlay(); }, false);
      btnClose.addEventListener('click', function (e) { stop(e); closeOverlay(); }, false);
      btnRefresh.addEventListener('click', function (e) { stop(e); refreshReport(); }, false);
      btnCopy.addEventListener('click', function (e) { stop(e); copyReport(); }, false);
      document.body.appendChild(overlay);
      refreshReport();
    } catch (e) { overlay = null; reportEl = null; }
  }

  try {
    window.addEventListener('keydown', function (e) {
      if (overlay && (e.key === 'Escape' || e.keyCode === 27)) {
        try { e.stopImmediatePropagation(); e.stopPropagation(); } catch (x) {}
        closeOverlay();
      }
    }, true);
  } catch (e) {}

  // ---- boot ----
  record('boot', 'diag ready app=' + ((window.__foliaNative && window.__foliaNative.version) || '?') + ' origin=' + location.origin, true);
  if (document.readyState === 'complete' || document.readyState === 'interactive') setTimeout(ensureUi, 1200);
  else {
    try { document.addEventListener('DOMContentLoaded', function () { setTimeout(ensureUi, 1200); }); } catch (e) {}
    setTimeout(ensureUi, 3000);
  }
  window.__foliaDiag = {
    report: function () { return buildReport(); },
    open: openOverlay,
    ring: function () { return ring.slice(); }
  };
})();

/* ---------------------------------------------------------------------------
 * Download bridge (added in 0.8.4-android.7).
 *
 * Folia exports files (settings backup, playlist JSON/M3U8, lyric export, ...)
 * through <a download href="blob:..."> clicks. Android WebView has no download
 * manager, so the click was silently lost. Keep the blob behind its object URL
 * and hand it to the native side, which writes it into Downloads/Folia.
 * ------------------------------------------------------------------------- */
(function () {
  'use strict';
  if (window.__foliaDownloadBridge) return;
  var B = window.FoliaAndroid;
  if (!B || typeof B.saveDownload !== 'function') return;
  window.__foliaDownloadBridge = true;

  var blobs = {};
  var origCreate = URL.createObjectURL ? URL.createObjectURL.bind(URL) : null;
  var origRevoke = URL.revokeObjectURL ? URL.revokeObjectURL.bind(URL) : null;

  if (origCreate) {
    URL.createObjectURL = function (obj) {
      var url = origCreate(obj);
      try { if (obj && typeof obj.size === 'number') blobs[url] = obj; } catch (e) {}
      return url;
    };
  }
  if (origRevoke) {
    URL.revokeObjectURL = function (url) {
      try {
        if (blobs[url]) {
          // Folia revokes right after clicking the link; keep the blob around long enough to read it.
          setTimeout(function () {
            try { delete blobs[url]; origRevoke(url); } catch (e) {}
          }, 120000);
          return;
        }
      } catch (e) {}
      try { origRevoke(url); } catch (e) {}
    };
  }

  function toast(msg) {
    try { if (B.toast) B.toast(msg); } catch (e) {}
  }

  function saveBlob(blob, name) {
    try {
      var reader = new FileReader();
      reader.onload = function () {
        try { B.saveDownload(name || 'folia-export', String(reader.result)); } catch (e) { toast('导出失败'); }
      };
      reader.onerror = function () { toast('导出失败：无法读取文件内容'); };
      reader.readAsDataURL(blob);
    } catch (e) { toast('导出失败'); }
  }

  function handleAnchor(a) {
    var href = a.getAttribute('href') || '';
    var dl = a.getAttribute('download');
    if (href.indexOf('data:') === 0 && dl !== null) {
      try { B.saveDownload(dl || 'folia-export', href); } catch (e) {}
      return true;
    }
    if (href.indexOf('blob:') === 0) {
      var blob = blobs[href];
      if (!blob) return false;
      saveBlob(blob, dl || 'folia-export');
      return true;
    }
    return false;
  }

  if (window.HTMLAnchorElement && HTMLAnchorElement.prototype && HTMLAnchorElement.prototype.click) {
    var origClick = HTMLAnchorElement.prototype.click;
    HTMLAnchorElement.prototype.click = function () {
      try { if (this.getAttribute && handleAnchor(this)) return; } catch (e) {}
      return origClick.apply(this, arguments);
    };
  }

  try {
    document.addEventListener('click', function (ev) {
      try {
        var a = ev.target && ev.target.closest ? ev.target.closest('a[download]') : null;
        if (a && handleAnchor(a)) { ev.preventDefault(); ev.stopPropagation(); }
      } catch (e) {}
    }, true);
  } catch (e) {}
})();


/* ---------------------------------------------------------------------------
 * Status pill (0.8.4-android.24): an optional clock + battery readout pinned to
 * the bottom-right corner, for the status bar the app hides in immersive mode.
 * Off by default; toggled in Settings -> Playback -> Phone (Android) through
 * the pref "status_overlay", which setPref announces as a "folia-pref" event.
 * ------------------------------------------------------------------------- */
(function () {
  'use strict';
  var bridge = window.FoliaAndroid;
  if (!bridge || typeof bridge.getPref !== 'function') return;
  var el = null;
  var timer = null;

  function prefOn() {
    try { return bridge.getPref('status_overlay') === '1'; } catch (e) { return false; }
  }

  function batteryText() {
    var pct = -1;
    try { if (typeof bridge.getBattery === 'function') pct = bridge.getBattery(); } catch (e) { pct = -1; }
    return (typeof pct === 'number' && pct >= 0) ? ' \u00b7 ' + Math.min(100, Math.round(pct)) + '%' : '';
  }

  function nowText() {
    var d = new Date();
    return ('0' + d.getHours()).slice(-2) + ':' + ('0' + d.getMinutes()).slice(-2);
  }

  function render() {
    if (!el) return;
    try { el.textContent = nowText() + batteryText(); } catch (e) {}
  }

  function ensure() {
    if (el && el.parentNode) return el;
    el = document.createElement('div');
    el.id = '__foliaStatus';
    el.setAttribute('aria-hidden', 'true');
    el.style.cssText = [
      'position:fixed', 'right:10px', 'bottom:8px', 'z-index:2147483000',
      'pointer-events:none', 'user-select:none', '-webkit-user-select:none',
      'padding:2px 9px', 'border-radius:999px', 'background:rgba(0,0,0,0.42)',
      'color:rgba(255,255,255,0.92)', 'font:500 11px/16px system-ui,-apple-system,sans-serif',
      'letter-spacing:0.02em', 'font-variant-numeric:tabular-nums',
      'text-shadow:0 1px 2px rgba(0,0,0,0.5)'
    ].join(';');
    (document.body || document.documentElement).appendChild(el);
    return el;
  }

  function apply() {
    if (prefOn()) {
      ensure();
      render();
      if (!timer) timer = setInterval(render, 10000);
    } else {
      if (timer) { clearInterval(timer); timer = null; }
      if (el && el.parentNode) el.parentNode.removeChild(el);
      el = null;
    }
  }

  window.addEventListener('folia-pref', function (e) {
    try {
      if (e && e.detail && e.detail.key === 'status_overlay') apply();
    } catch (err) {}
  });

  if (document.readyState === 'loading') {
    document.addEventListener('DOMContentLoaded', apply, { once: true });
  } else {
    apply();
  }
})();
