package be.ictstorm.jarvisscreen;

import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import org.json.JSONObject;

/** Small HTTP client for the Jarvis server on the Pi. Every call blocks: run it on a thread of our own. */
final class PiLink {
    private final String base;
    private final String key;
    private volatile HttpURLConnection polling;

    PiLink(String base, String key) {
        String b = base == null ? "" : base.trim();
        while (b.endsWith("/")) b = b.substring(0, b.length() - 1);
        this.base = b;
        this.key = key == null ? "" : key.trim();
    }

    boolean configured() {
        return base.startsWith("http://") || base.startsWith("https://");
    }

    String host() {
        try {
            return new URL(base).getHost();
        } catch (Exception e) {
            return "";
        }
    }

    /** Long poll: waits up to ~25 s on the Pi for new events. */
    JSONObject events(long after, String boot, String device) throws Exception {
        String url = base + "/api/screen/events?after=" + after
            + "&boot=" + URLEncoder.encode(boot == null ? "" : boot, "UTF-8")
            + "&device=" + URLEncoder.encode(device == null ? "" : device, "UTF-8");
        HttpURLConnection c = open(url, "GET", 35000);
        polling = c;
        try {
            return new JSONObject(read(c));
        } finally {
            polling = null;
            c.disconnect();
        }
    }

    JSONObject post(String path, JSONObject body) throws Exception {
        HttpURLConnection c = open(base + path, "POST", 10000);
        try {
            byte[] data = body.toString().getBytes(StandardCharsets.UTF_8);
            c.setDoOutput(true);
            c.setRequestProperty("Content-Type", "application/json");
            c.setFixedLengthStreamingMode(data.length);
            OutputStream out = c.getOutputStream();
            try {
                out.write(data);
            } finally {
                out.close();
            }
            return new JSONObject(read(c));
        } finally {
            c.disconnect();
        }
    }

    /** Stops a long poll that is waiting, so the plugin can stop within its 3 s. */
    void abort() {
        HttpURLConnection c = polling;
        if (c != null) {
            try {
                c.disconnect();
            } catch (Exception ignored) {
            }
        }
    }

    private HttpURLConnection open(String url, String method, int readTimeout) throws Exception {
        HttpURLConnection c = (HttpURLConnection) new URL(url).openConnection();
        c.setRequestMethod(method);
        c.setConnectTimeout(5000);
        c.setReadTimeout(readTimeout);
        c.setUseCaches(false);
        c.setRequestProperty("X-Jarvis-Key", key);
        return c;
    }

    private static String read(HttpURLConnection c) throws Exception {
        int code = c.getResponseCode();
        if (code == 401) throw new IllegalStateException("Wrong Jarvis key");
        if (code < 200 || code >= 300) throw new IllegalStateException("Jarvis answered HTTP " + code);
        InputStream in = c.getInputStream();
        try {
            ByteArrayOutputStream buf = new ByteArrayOutputStream();
            byte[] chunk = new byte[8192];
            int n;
            while ((n = in.read(chunk)) > 0) {
                buf.write(chunk, 0, n);
                if (buf.size() > 512 * 1024) throw new IllegalStateException("Answer too big");
            }
            return new String(buf.toByteArray(), StandardCharsets.UTF_8);
        } finally {
            in.close();
        }
    }
}
