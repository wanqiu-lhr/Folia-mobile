package top.izuna.foliaandroid;

import android.content.Context;
import android.content.res.AssetManager;
import android.os.Environment;
import android.util.Log;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.BufferedInputStream;
import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.io.PushbackInputStream;
import java.net.HttpURLConnection;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.net.ServerSocket;
import java.net.URL;
import java.net.Socket;
import java.net.URLDecoder;
import java.nio.charset.StandardCharsets;
import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Date;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.TimeZone;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * Loopback HTTP server for the bundled Folia web build.
 *
 * It serves:
 *   /                    the static web bundle from assets/www
 *   /__folia_native/*    native shim JS from assets/native
 *   /__fs/list?path=...  directory listing (JSON) relative to external storage root
 *   /__fs/file?path=...  raw file bytes (Range supported) relative to external storage root
 *
 * Bound to 127.0.0.1 only, so nothing outside the device can reach it.
 */
public class AppServer {
    private static final String TAG = "FoliaServer";
    private static final int MAX_HEADER_BYTES = 64 * 1024;

    private final Context context;
    private final AssetManager assets;
    private final int port;
    private ServerSocket serverSocket;
    private ExecutorService pool;
    private volatile boolean running = false;
    private Thread acceptThread;

    /**
     * Fixed first-choice port. WebView storage (localStorage / IndexedDB, i.e. settings, sign-ins, the local
     * music library) is keyed by origin, and the origin contains the port: an ephemeral port meant every launch
     * looked like a brand-new install (first-run prompts again, nothing remembered). A stable port keeps one
     * origin across launches; the next few ports are tried if the first one is still busy.
     */
    public static final int PREFERRED_PORT = 37821;

    public AppServer(Context context) throws IOException {
        this.context = context.getApplicationContext();
        this.assets = this.context.getAssets();
        ServerSocket bound = null;
        for (int p = PREFERRED_PORT; p < PREFERRED_PORT + 12 && bound == null; p++) {
            try {
                ServerSocket cand = new ServerSocket();
                cand.setReuseAddress(true);
                cand.bind(new InetSocketAddress(InetAddress.getByName("127.0.0.1"), p), 64);
                bound = cand;
            } catch (IOException ignored) {
                // try the next port
            }
        }
        if (bound == null) bound = new ServerSocket(0, 64, InetAddress.getByName("127.0.0.1"));
        this.serverSocket = bound;
        this.port = bound.getLocalPort();
    }

    public int getPort() { return port; }

    public void start() {
        running = true;
        pool = Executors.newCachedThreadPool();
        acceptThread = new Thread(() -> {
            while (running) {
                try {
                    Socket s = serverSocket.accept();
                    s.setSoTimeout(30000);
                    s.setTcpNoDelay(true);
                    pool.execute(() -> handle(s));
                } catch (IOException e) {
                    if (running) Log.w(TAG, "accept failed", e);
                }
            }
        }, "folia-http-accept");
        acceptThread.start();
    }

    public void stop() {
        running = false;
        try { serverSocket.close(); } catch (IOException ignored) {}
        if (pool != null) pool.shutdownNow();
    }

    // ------------------------------------------------------------------ HTTP core

    private void handle(Socket socket) {
        try {
            InputStream rawIn = new BufferedInputStream(socket.getInputStream(), 16384);
            OutputStream out = socket.getOutputStream();
            String head = readHead(rawIn);
            if (head == null) return;
            String[] lines = head.split("\r\n");
            if (lines.length == 0) return;
            String[] reqParts = lines[0].split(" ");
            if (reqParts.length < 2) return;
            String method = reqParts[0].toUpperCase(Locale.ROOT);
            String target = reqParts[1];
            Map<String, String> headers = new HashMap<>();
            for (int i = 1; i < lines.length; i++) {
                int idx = lines[i].indexOf(':');
                if (idx > 0) headers.put(lines[i].substring(0, idx).trim().toLowerCase(Locale.ROOT), lines[i].substring(idx + 1).trim());
            }
            boolean headOnly = "HEAD".equals(method);
            String path = target;
            String query = "";
            int q = target.indexOf('?');
            if (q >= 0) { path = target.substring(0, q); query = target.substring(q + 1); }
            Map<String, String> params = parseQuery(query);

            boolean isProxy = path.equals("/api/lyric-proxy")
                    || path.equals("/kugou") || path.startsWith("/kugou/")
                    || path.equals("/qq") || path.startsWith("/qq/")
                    || path.equals("/netease") || path.startsWith("/netease/");
            // Proxy routes take any method (the music APIs use POST for many calls); the asset / fs / diag
            // routes are read-only except for the JS log sink.
            if (!isProxy && !path.equals("/__diag/js") && !"GET".equals(method) && !headOnly) {
                sendText(out, 405, "Method Not Allowed", "text/plain");
                return;
            }

            if (path.equals("/api/lyric-proxy")) {
                // Folia's lyric/cover relay (whitelisted upstream hosts) runs on the bundled Node runtime, port 3904.
                handleProxy(out, 3904, "/lyric-proxy", query, method, headers, rawIn, headOnly);
            } else if (path.equals("/kugou") || path.startsWith("/kugou/")) {
                handleProxy(out, 3902, path.substring(6), query, method, headers, rawIn, headOnly);
            } else if (path.equals("/qq") || path.startsWith("/qq/")) {
                handleProxy(out, 3903, path.substring(3), query, method, headers, rawIn, headOnly);
            } else if (path.equals("/netease") || path.startsWith("/netease/")) {
                handleProxy(out, 3901, path.substring(8), query, method, headers, rawIn, headOnly);
            } else if (path.equals("/__diag/logs")) {
                handleDiagLogs(out, headOnly);
            } else if (path.equals("/__diag/js")) {
                handleDiagJs(out, rawIn, headers);
            } else if (path.equals("/__fs/list")) {
                handleFsList(out, params, headOnly);
            } else if (path.equals("/__fs/file")) {
                handleFsFile(out, params, headers, headOnly);
            } else if (path.startsWith("/__folia_native/")) {
                handleNativeAsset(out, path.substring("/__folia_native/".length()), headOnly);
            } else if (path.equals("/__folia_sources/web.mjs")) {
                // NetEase web source module (external web source interface v1), kept under assets/native because
                // aapt skips asset directories whose names start with an underscore.
                handleNativeAsset(out, "web.mjs", headOnly);
            } else {
                handleStatic(out, path, headOnly);
            }
        } catch (Exception e) {
            Log.w(TAG, "request failed", e);
        } finally {
            try { socket.close(); } catch (IOException ignored) {}
        }
    }

    private static String readHead(InputStream in) throws IOException {
        ByteArrayOutputStream buf = new ByteArrayOutputStream(1024);
        int b0 = -1, b1 = -1, b2 = -1;
        while (buf.size() < MAX_HEADER_BYTES) {
            int b = in.read();
            if (b < 0) return buf.size() == 0 ? null : buf.toString("UTF-8");
            buf.write(b);
            // Head ends with CRLFCRLF, or LFLF for lenient clients.
            if (b0 == '\n' && b == '\n') break;
            if (b2 == '\r' && b1 == '\n' && b0 == '\r' && b == '\n') break;
            b2 = b1; b1 = b0; b0 = b;
        }
        return buf.toString("UTF-8");
    }

    private static Map<String, String> parseQuery(String query) {
        Map<String, String> map = new HashMap<>();
        if (query == null || query.isEmpty()) return map;
        for (String pair : query.split("&")) {
            int i = pair.indexOf('=');
            try {
                if (i >= 0) map.put(URLDecoder.decode(pair.substring(0, i), "UTF-8"), URLDecoder.decode(pair.substring(i + 1), "UTF-8"));
                else map.put(URLDecoder.decode(pair, "UTF-8"), "");
            } catch (Exception ignored) {}
        }
        return map;
    }

    private static void sendText(OutputStream out, int code, String body, String type) throws IOException {
        byte[] bytes = body.getBytes(StandardCharsets.UTF_8);
        String header = "HTTP/1.1 " + code + " " + reason(code) + "\r\n" +
                "Content-Type: " + type + "; charset=utf-8\r\n" +
                "Content-Length: " + bytes.length + "\r\n" +
                "Connection: close\r\n\r\n";
        out.write(header.getBytes(StandardCharsets.UTF_8));
        out.write(bytes);
        out.flush();
    }

    private static String reason(int code) {
        switch (code) {
            case 200: return "OK";
            case 206: return "Partial Content";
            case 304: return "Not Modified";
            case 400: return "Bad Request";
            case 403: return "Forbidden";
            case 404: return "Not Found";
            case 405: return "Method Not Allowed";
            case 416: return "Range Not Satisfiable";
            default: return "OK";
        }
    }

    // ------------------------------------------------------------------ static assets

    private void handleStatic(OutputStream out, String path, boolean headOnly) throws IOException {
        if (path.equals("/")) path = "/index.html";
        String rel = path.startsWith("/") ? path.substring(1) : path;
        if (rel.contains("..")) { sendText(out, 404, "not found", "text/plain"); return; }

        boolean isIndex = rel.equals("index.html");
        try {
            if (isIndex) {
                byte[] html = readAsset("www/index.html");
                String text = new String(html, StandardCharsets.UTF_8);
                String injection = "<script src=\"/__folia_native/shim.js\"></script>";
                int idx = text.indexOf("</head>");
                if (idx >= 0) text = text.substring(0, idx) + injection + text.substring(idx);
                else text = injection + text;
                byte[] bytes = text.getBytes(StandardCharsets.UTF_8);
                String header = "HTTP/1.1 200 OK\r\n" +
                        "Content-Type: text/html; charset=utf-8\r\n" +
                        "Cache-Control: no-cache\r\n" +
                        "Content-Length: " + bytes.length + "\r\n" +
                        "Connection: close\r\n\r\n";
                out.write(header.getBytes(StandardCharsets.UTF_8));
                if (!headOnly) out.write(bytes);
                out.flush();
                return;
            }
            InputStream in = assets.open("www/" + rel);
            String mime = mimeFor(rel);
            String cache = rel.startsWith("assets/") ? "public, max-age=31536000, immutable" : "no-cache";
            String header = "HTTP/1.1 200 OK\r\n" +
                    "Content-Type: " + mime + "\r\n" +
                    "Cache-Control: " + cache + "\r\n" +
                    "Connection: close\r\n\r\n";
            out.write(header.getBytes(StandardCharsets.UTF_8));
            if (!headOnly) streamCopy(in, out);
            out.flush();
            in.close();
        } catch (IOException e) {
            // SPA fallback for extension-less routes
            if (!rel.contains(".")) {
                sendText(out, 404, "not found", "text/plain");
            } else {
                sendText(out, 404, "not found", "text/plain");
            }
        }
    }

    private void handleNativeAsset(OutputStream out, String rel, boolean headOnly) throws IOException {
        if (rel.contains("..")) { sendText(out, 404, "not found", "text/plain"); return; }
        try {
            byte[] data = readAsset("native/" + rel);
            String header = "HTTP/1.1 200 OK\r\n" +
                    "Content-Type: " + mimeFor(rel) + "\r\n" +
                    "Cache-Control: no-cache\r\n" +
                    "Content-Length: " + data.length + "\r\n" +
                    "Connection: close\r\n\r\n";
            out.write(header.getBytes(StandardCharsets.UTF_8));
            if (!headOnly) out.write(data);
            out.flush();
        } catch (IOException e) {
            sendText(out, 404, "not found", "text/plain");
        }
    }

    private byte[] readAsset(String name) throws IOException {
        try (InputStream in = assets.open(name)) {
            ByteArrayOutputStream bos = new ByteArrayOutputStream();
            byte[] buf = new byte[65536];
            int n;
            while ((n = in.read(buf)) > 0) bos.write(buf, 0, n);
            return bos.toByteArray();
        }
    }

    private static void streamCopy(InputStream in, OutputStream out) throws IOException {
        byte[] buf = new byte[65536];
        int n;
        while ((n = in.read(buf)) > 0) out.write(buf, 0, n);
    }

    private static String mimeFor(String name) {
        String lower = name.toLowerCase(Locale.ROOT);
        if (lower.endsWith(".html") || lower.endsWith(".htm")) return "text/html; charset=utf-8";
        if (lower.endsWith(".js") || lower.endsWith(".mjs")) return "text/javascript; charset=utf-8";
        if (lower.endsWith(".css")) return "text/css; charset=utf-8";
        if (lower.endsWith(".json")) return "application/json; charset=utf-8";
        if (lower.endsWith(".svg")) return "image/svg+xml";
        if (lower.endsWith(".png")) return "image/png";
        if (lower.endsWith(".jpg") || lower.endsWith(".jpeg")) return "image/jpeg";
        if (lower.endsWith(".webp")) return "image/webp";
        if (lower.endsWith(".gif")) return "image/gif";
        if (lower.endsWith(".ico")) return "image/x-icon";
        if (lower.endsWith(".woff2")) return "font/woff2";
        if (lower.endsWith(".woff")) return "font/woff";
        if (lower.endsWith(".ttf")) return "font/ttf";
        if (lower.endsWith(".otf")) return "font/otf";
        if (lower.endsWith(".wasm")) return "application/wasm";
        if (lower.endsWith(".mp3")) return "audio/mpeg";
        if (lower.endsWith(".mp4")) return "video/mp4";
        if (lower.endsWith(".webm")) return "video/webm";
        if (lower.endsWith(".wav")) return "audio/wav";
        if (lower.endsWith(".txt") || lower.endsWith(".md")) return "text/plain; charset=utf-8";
        if (lower.endsWith(".map")) return "application/json";
        return "application/octet-stream";
    }

    // ------------------------------------------------------------------ filesystem bridge

    private File resolveRelative(String rel) throws IOException {
        File base = Environment.getExternalStorageDirectory();
        if (rel == null) rel = "";
        while (rel.startsWith("/")) rel = rel.substring(1);
        File f = rel.isEmpty() ? base : new File(base, rel);
        String canonicalBase = base.getCanonicalPath();
        String canonical = f.getCanonicalPath();
        if (!canonical.equals(canonicalBase) && !canonical.startsWith(canonicalBase + File.separator)) {
            throw new IOException("outside root");
        }
        return f;
    }

    private static boolean isSkippedDir(String name) {
        return name.equals("Android") || name.equals("$RECYCLE.BIN") || name.equals("System Volume Information")
                || name.equals("LOST.DIR") || name.equals(".thumbnails") || name.equals(".Trash");
    }

    private void handleFsList(OutputStream out, Map<String, String> params, boolean headOnly) throws IOException {
        if (!StorageUtil.hasStorageAccess(context)) {
            sendText(out, 403, "{\"error\":\"permission\"}", "application/json");
            return;
        }
        try {
            File dir = resolveRelative(params.get("path"));
            if (!dir.exists() || !dir.isDirectory()) {
                sendText(out, 404, "{\"error\":\"not-found\"}", "application/json");
                return;
            }
            File[] children = dir.listFiles();
            StringBuilder sb = new StringBuilder(4096);
            sb.append("{\"name\":").append(jsonString(dir.getName())).append(",\"entries\":[");
            boolean first = true;
            if (children != null) {
                for (File c : children) {
                    boolean isDir = c.isDirectory();
                    if (isDir && c.getName().startsWith(".")) continue;
                    if (isDir && isSkippedDir(c.getName())) continue;
                    if (!first) sb.append(',');
                    first = false;
                    sb.append("{\"name\":").append(jsonString(c.getName()))
                      .append(",\"kind\":").append(isDir ? "\"directory\"" : "\"file\"")
                      .append(",\"size\":").append(isDir ? 0 : c.length())
                      .append(",\"mtime\":").append(c.lastModified())
                      .append('}');
                }
            }
            sb.append("]}");
            sendText(out, 200, sb.toString(), "application/json");
        } catch (Exception e) {
            sendText(out, 400, "{\"error\":\"bad-path\"}", "application/json");
        }
    }

    private void handleFsFile(OutputStream out, Map<String, String> params, Map<String, String> headers, boolean headOnly) throws IOException {
        if (!StorageUtil.hasStorageAccess(context)) {
            sendText(out, 403, "{\"error\":\"permission\"}", "application/json");
            return;
        }
        File file;
        try {
            file = resolveRelative(params.get("path"));
        } catch (Exception e) {
            sendText(out, 400, "bad path", "text/plain");
            return;
        }
        if (!file.exists() || !file.isFile()) {
            sendText(out, 404, "not found", "text/plain");
            return;
        }
        long total = file.length();
        long start = 0, end = total - 1;
        boolean partial = false;
        String range = headers.get("range");
        if (range != null && range.startsWith("bytes=")) {
            try {
                String spec = range.substring(6);
                int comma = spec.indexOf(',');
                if (comma >= 0) spec = spec.substring(0, comma);
                int dash = spec.indexOf('-');
                if (dash >= 0) {
                    String a = spec.substring(0, dash).trim();
                    String b = spec.substring(dash + 1).trim();
                    if (a.isEmpty()) {
                        long suffix = Long.parseLong(b);
                        start = Math.max(0, total - suffix);
                    } else {
                        start = Long.parseLong(a);
                        if (!b.isEmpty()) end = Math.min(total - 1, Long.parseLong(b));
                    }
                    if (start > end || start >= total) {
                        out.write(("HTTP/1.1 416 Range Not Satisfiable\r\nContent-Range: bytes */" + total + "\r\nConnection: close\r\n\r\n").getBytes(StandardCharsets.UTF_8));
                        out.flush();
                        return;
                    }
                    partial = true;
                }
            } catch (Exception ignored) { start = 0; end = total - 1; partial = false; }
        }
        long len = end - start + 1;
        StringBuilder h = new StringBuilder();
        h.append(partial ? "HTTP/1.1 206 Partial Content\r\n" : "HTTP/1.1 200 OK\r\n");
        h.append("Content-Type: ").append(mimeFor(file.getName())).append("\r\n");
        h.append("Accept-Ranges: bytes\r\n");
        if (partial) h.append("Content-Range: bytes ").append(start).append('-').append(end).append('/').append(total).append("\r\n");
        h.append("Content-Length: ").append(len).append("\r\n");
        h.append("Last-Modified: ").append(httpDate(file.lastModified())).append("\r\n");
        h.append("Cache-Control: no-store\r\n");
        h.append("Connection: close\r\n\r\n");
        out.write(h.toString().getBytes(StandardCharsets.UTF_8));
        if (!headOnly) {
            try (FileInputStream fis = new FileInputStream(file)) {
                long skipped = 0;
                while (skipped < start) {
                    long s = fis.skip(start - skipped);
                    if (s <= 0) break;
                    skipped += s;
                }
                byte[] buf = new byte[65536];
                long remaining = len;
                while (remaining > 0) {
                    int n = fis.read(buf, 0, (int) Math.min(buf.length, remaining));
                    if (n <= 0) break;
                    out.write(buf, 0, n);
                    remaining -= n;
                }
            }
        }
        out.flush();
    }

    // ------------------------------------------------------------------ local Node backend reverse proxy

    private static final long MAX_BODY_BYTES = 32L * 1024 * 1024;
    private static final long MAX_RESPONSE_BYTES = 96L * 1024 * 1024;

    private void handleProxy(OutputStream out, int port, String restPath, String query, String method,
                             Map<String, String> headers, InputStream in, boolean headOnly) throws IOException {
        long t0 = System.currentTimeMillis();
        String outcome = "not-sent";
        int respSize = 0;
        String upstreamPath = restPath == null || restPath.isEmpty() ? "/" : restPath;
        if (!upstreamPath.startsWith("/")) upstreamPath = "/" + upstreamPath;
        String urlStr = "http://127.0.0.1:" + port + upstreamPath + (query == null || query.isEmpty() ? "" : "?" + query);
        try {
            byte[] body = null;
            try {
                String te = headers.get("transfer-encoding");
                String cl = headers.get("content-length");
                if (te != null && te.toLowerCase(Locale.ROOT).contains("chunked")) {
                    body = readChunkedBody(in);
                } else if (cl != null) {
                    long len = Long.parseLong(cl.trim());
                    if (len > MAX_BODY_BYTES) len = MAX_BODY_BYTES;
                    body = readFixedBody(in, (int) len);
                }
            } catch (Exception e) {
                outcome = "bad-body " + e.getClass().getSimpleName();
                sendText(out, 400, "bad request body", "text/plain");
                return;
            }

            HttpURLConnection conn = null;
            try {
                URL url = new URL(urlStr);
                conn = (HttpURLConnection) url.openConnection();
                setConnMethod(conn, method);
                conn.setInstanceFollowRedirects(false);
                conn.setConnectTimeout(5000);
                conn.setReadTimeout(120000);
                conn.setUseCaches(false);
                for (Map.Entry<String, String> e : headers.entrySet()) {
                    String k = e.getKey();
                    String lk = k.toLowerCase(Locale.ROOT);
                    if (lk.equals("host") || lk.equals("connection") || lk.equals("keep-alive") || lk.equals("proxy-connection")
                            || lk.equals("accept-encoding") || lk.equals("content-length") || lk.equals("transfer-encoding")
                            || lk.equals("upgrade") || lk.equals("te") || lk.equals("trailer") || lk.equals("expect")
                            || lk.equals("origin") || lk.equals("referer")) continue;
                    conn.setRequestProperty(k, e.getValue());
                }
                if (body != null && body.length > 0 && !"GET".equals(method) && !"HEAD".equals(method)) {
                    conn.setDoOutput(true);
                    conn.setFixedLengthStreamingMode(body.length);
                    OutputStream os = conn.getOutputStream();
                    os.write(body);
                    os.flush();
                    os.close();
                }
                int status = conn.getResponseCode();
                if (status < 0) { outcome = "no-status"; sendText(out, 502, "{\"error\":\"backend-unavailable\"}", "application/json"); return; }
                InputStream ris = status >= 400 ? conn.getErrorStream() : conn.getInputStream();
                byte[] resp = ris == null ? new byte[0] : readLimited(ris, MAX_RESPONSE_BYTES);
                if (ris != null) ris.close();
                respSize = resp.length;
                outcome = String.valueOf(status);

                StringBuilder h = new StringBuilder(512);
                String reason = conn.getResponseMessage();
                h.append("HTTP/1.1 ").append(status).append(' ').append(reason == null ? reason(status) : reason).append("\r\n");
                Map<String, List<String>> rh = conn.getHeaderFields();
                for (Map.Entry<String, List<String>> e : rh.entrySet()) {
                    String k = e.getKey();
                    if (k == null) continue;
                    String lk = k.toLowerCase(Locale.ROOT);
                    if (lk.equals("transfer-encoding") || lk.equals("connection") || lk.equals("keep-alive") || lk.equals("content-length")) continue;
                    List<String> vals = e.getValue();
                    if (vals == null) continue;
                    for (String v : vals) h.append(k).append(": ").append(v).append("\r\n");
                }
                h.append("Content-Length: ").append(resp.length).append("\r\n");
                h.append("Connection: close\r\n\r\n");
                out.write(h.toString().getBytes(StandardCharsets.UTF_8));
                if (!headOnly) out.write(resp);
                out.flush();
            } catch (Exception e) {
                outcome = "ERR " + e.getClass().getSimpleName() + (e.getMessage() == null ? "" : (": " + e.getMessage()));
                Log.w(TAG, "proxy -> " + port + " failed: " + e);
                sendText(out, 502, "{\"error\":\"backend-unavailable\"}", "application/json");
            } finally {
                if (conn != null) conn.disconnect();
            }
        } finally {
            String qs = query == null ? "" : query;
            if (qs.length() > 100) qs = qs.substring(0, 100) + "…";
            ring(PROXY_LOG, nowHms() + " " + method + " :" + port + upstreamPath + (qs.isEmpty() ? "" : "?" + qs)
                    + " -> " + outcome + " " + respSize + "B " + (System.currentTimeMillis() - t0) + "ms", 300);
        }
    }

    /** HttpURLConnection on Android refuses PATCH; fall back to POST + override header for it. */
    private static void setConnMethod(HttpURLConnection conn, String method) throws java.net.ProtocolException {
        try {
            conn.setRequestMethod(method);
        } catch (java.net.ProtocolException e) {
            if ("PATCH".equals(method)) {
                conn.setRequestMethod("POST");
                conn.setRequestProperty("X-HTTP-Method-Override", "PATCH");
            } else {
                throw e;
            }
        }
    }

    private static byte[] readFixedBody(InputStream in, int len) throws IOException {
        byte[] buf = new byte[len];
        int off = 0;
        while (off < len) {
            int n = in.read(buf, off, len - off);
            if (n <= 0) break;
            off += n;
        }
        if (off == len) return buf;
        byte[] cut = new byte[off];
        System.arraycopy(buf, 0, cut, 0, off);
        return cut;
    }

    private static byte[] readChunkedBody(InputStream in) throws IOException {
        ByteArrayOutputStream bos = new ByteArrayOutputStream(4096);
        java.io.BufferedReader reader = null;
        // chunked decoding over the raw stream
        while (true) {
            String line = readLine(in);
            if (line == null) break;
            int semi = line.indexOf(';');
            if (semi >= 0) line = line.substring(0, semi);
            line = line.trim();
            if (line.isEmpty()) continue;
            long size;
            try { size = Long.parseLong(line, 16); } catch (Exception e) { break; }
            if (size == 0) { readLine(in); break; }
            byte[] chunk = readFixedBody(in, (int) Math.min(size, 16 * 1024 * 1024));
            bos.write(chunk);
            readLine(in);
            if (bos.size() > MAX_BODY_BYTES) break;
        }
        return bos.toByteArray();
    }

    private static String readLine(InputStream in) throws IOException {
        ByteArrayOutputStream bos = new ByteArrayOutputStream(32);
        int b;
        while ((b = in.read()) >= 0) {
            if (b == '\n') break;
            if (b != '\r') bos.write(b);
        }
        return bos.size() == 0 ? null : bos.toString("UTF-8");
    }

    private static byte[] readLimited(InputStream in, long limit) throws IOException {
        ByteArrayOutputStream bos = new ByteArrayOutputStream(8192);
        byte[] buf = new byte[65536];
        long total = 0;
        int n;
        while ((n = in.read(buf)) > 0) {
            total += n;
            if (total > limit) break;
            bos.write(buf, 0, n);
        }
        return bos.toByteArray();
    }

    // ------------------------------------------------------------------ diagnostics (/__diag/*)

    private static final java.util.concurrent.ConcurrentLinkedDeque<String> PROXY_LOG = new java.util.concurrent.ConcurrentLinkedDeque<>();
    private static final java.util.concurrent.ConcurrentLinkedDeque<String> JS_LOG = new java.util.concurrent.ConcurrentLinkedDeque<>();

    private static void ring(java.util.concurrent.ConcurrentLinkedDeque<String> q, String line, int max) {
        try {
            q.addLast(line);
            while (q.size() > max) q.pollFirst();
        } catch (Exception ignored) {}
    }

    private static String nowHms() {
        return new SimpleDateFormat("HH:mm:ss.SSS", Locale.US).format(new Date());
    }

    private static String tailFile(File f, int maxBytes) {
        if (f == null || !f.exists() || !f.isFile()) return "";
        try (java.io.RandomAccessFile raf = new java.io.RandomAccessFile(f, "r")) {
            long len = raf.length();
            long start = Math.max(0, len - maxBytes);
            raf.seek(start);
            byte[] buf = new byte[(int) (len - start)];
            raf.readFully(buf);
            return new String(buf, StandardCharsets.UTF_8);
        } catch (Exception e) {
            return "(cannot read " + f + ": " + e + ")";
        }
    }

    private void handleDiagLogs(OutputStream out, boolean headOnly) throws IOException {
        JSONObject root = new JSONObject();
        try {
            root.put("time", nowHms());
            root.put("version", MainActivity.VERSION);
            JSONObject node = new JSONObject();
            File dir = NodeRuntime.getAppDir();
            node.put("state", NodeRuntime.state);
            node.put("exitCode", NodeRuntime.exitCode == Integer.MIN_VALUE ? JSONObject.NULL : NodeRuntime.exitCode);
            node.put("error", NodeRuntime.lastError == null ? "" : NodeRuntime.lastError);
            node.put("dir", dir == null ? "" : dir.getAbsolutePath());
            node.put("extracted", dir != null && new File(dir, NodeRuntime.MARKER).exists());
            root.put("node", node);
            try { root.put("mediaSession", PlaybackService.stateJson(this.context)); } catch (Exception ignored) {}
            if (dir != null) {
                File tmp = new File(dir, ".tmp");
                root.put("statusRaw", tailFile(new File(tmp, "status.json"), 20000));
                root.put("nodeLog", tailFile(new File(tmp, "node.log"), 24000));
            } else {
                root.put("statusRaw", "");
                root.put("nodeLog", "");
            }
            JSONArray px = new JSONArray();
            for (String s : PROXY_LOG) px.put(s);
            root.put("proxyLog", px);
            JSONArray js = new JSONArray();
            for (String s : JS_LOG) js.put(s);
            root.put("jsLog", js);
        } catch (Exception e) {
            root = new JSONObject();
            try { root.put("error", String.valueOf(e)); } catch (Exception ignored) {}
        }
        byte[] bytes = root.toString().getBytes(StandardCharsets.UTF_8);
        String header = "HTTP/1.1 200 OK\r\n" +
                "Content-Type: application/json; charset=utf-8\r\n" +
                "Cache-Control: no-store\r\n" +
                "Content-Length: " + bytes.length + "\r\n" +
                "Connection: close\r\n\r\n";
        out.write(header.getBytes(StandardCharsets.UTF_8));
        if (!headOnly) out.write(bytes);
        out.flush();
    }

    private void handleDiagJs(OutputStream out, InputStream in, Map<String, String> headers) throws IOException {
        try {
            String te = headers.get("transfer-encoding");
            String cl = headers.get("content-length");
            byte[] body = new byte[0];
            if (te != null && te.toLowerCase(Locale.ROOT).contains("chunked")) {
                body = readChunkedBody(in);
            } else if (cl != null) {
                long len = Math.min(Long.parseLong(cl.trim()), 256 * 1024);
                body = readFixedBody(in, (int) len);
            }
            String text = new String(body, StandardCharsets.UTF_8);
            for (String line : text.split("\n")) {
                if (line == null) continue;
                String t = line.trim();
                if (t.isEmpty()) continue;
                if (t.length() > 700) t = t.substring(0, 700) + "…";
                ring(JS_LOG, t, 400);
            }
        } catch (Exception e) {
            Log.w(TAG, "diag js failed: " + e);
        }
        sendText(out, 200, "{\"ok\":true}", "application/json");
    }

    private static String httpDate(long millis) {
        SimpleDateFormat fmt = new SimpleDateFormat("EEE, dd MMM yyyy HH:mm:ss 'GMT'", Locale.US);
        fmt.setTimeZone(TimeZone.getTimeZone("GMT"));
        return fmt.format(new Date(millis));
    }

    static String jsonString(String s) {
        if (s == null) return "null";
        StringBuilder sb = new StringBuilder(s.length() + 16);
        sb.append('"');
        for (int i = 0; i < s.length(); i++) {
            char c = s.charAt(i);
            switch (c) {
                case '"': sb.append("\\\""); break;
                case '\\': sb.append("\\\\"); break;
                case '\n': sb.append("\\n"); break;
                case '\r': sb.append("\\r"); break;
                case '\t': sb.append("\\t"); break;
                default:
                    if (c < 0x20) sb.append(String.format(Locale.ROOT, "\\u%04x", (int) c));
                    else sb.append(c);
            }
        }
        sb.append('"');
        return sb.toString();
    }
}
