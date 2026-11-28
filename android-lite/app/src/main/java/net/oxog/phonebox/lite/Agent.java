package net.oxog.phonebox.lite;

import android.content.Context;
import android.content.SharedPreferences;
import android.os.Build;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.URL;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

import javax.net.ssl.HttpsURLConnection;
import javax.net.ssl.SSLSocketFactory;

/**
 * The paired computer and the HTTPS requests to its agent over Wi-Fi: https://&lt;pc-address&gt;:&lt;port&gt;, a Bearer
 * token, and the agent's self-signed certificate pinned by fingerprint (the same scheme as the full app).
 *
 * KitKat has no "adb reverse", so unlike the full app there is no USB route.
 */
final class Agent {
    static final String VERSION = "0.5.0";

    private final SharedPreferences prefs;
    private volatile int preferred = 0;
    private SSLSocketFactory factory;
    private String factoryPin;

    Agent(Context context) {
        prefs = context.getApplicationContext().getSharedPreferences("agent", Context.MODE_PRIVATE);
    }

    boolean paired() { return prefs.getString("token", null) != null && hosts().size() > 0; }
    String pcName() { return prefs.getString("pc", "your computer"); }
    String fingerprint() { return prefs.getString("fingerprint", ""); }
    private String token() { return prefs.getString("token", ""); }
    private int port() { return prefs.getInt("port", 0); }

    List<String> hosts() {
        List<String> out = new ArrayList<String>();
        for (String h : prefs.getString("hosts", "").split(",")) if (h.trim().length() > 0) out.add(h.trim());
        return out;
    }

    String currentHost() {
        List<String> h = hosts();
        return h.isEmpty() ? "" : h.get(Math.min(preferred, h.size() - 1));
    }

    synchronized void save(String pc, String fingerprint, int port, List<String> hosts, String token) {
        StringBuilder sb = new StringBuilder();
        for (String h : hosts) { if (sb.length() > 0) sb.append(','); sb.append(h); }
        prefs.edit().putString("pc", pc).putString("fingerprint", fingerprint.toLowerCase())
            .putInt("port", port).putString("hosts", sb.toString()).putString("token", token).commit();
        factory = null;
        preferred = 0;
    }

    synchronized void forget() {
        prefs.edit().remove("pc").remove("fingerprint").remove("port").remove("hosts").remove("token").commit();
        factory = null;
    }

    /** A random id for this device, so the agent lists it under Settings › Phones and can give it its own settings. */
    String deviceId() {
        String id = prefs.getString("device", null);
        // the agent accepts up to 32 letters and digits (a UUID without its dashes)
        if (id == null || id.length() > 32 || id.contains("-")) {
            id = UUID.randomUUID().toString().replace("-", "");
            prefs.edit().putString("device", id).commit();
        }
        return id;
    }

    static String model() { return Build.MANUFACTURER + " " + Build.MODEL + " (Lite)"; }

    private synchronized SSLSocketFactory factory() {
        String pin = fingerprint();
        if (factory == null || !pin.equals(factoryPin)) {
            factory = Tls.pinned(pin);
            factoryPin = pin;
        }
        return factory;
    }

    /**
     * Opens a request, trying the last address that worked first, then the others. POSTs are sent with an empty
     * body (the agent takes its parameters in the query). The caller reads and disconnects the connection.
     */
    HttpsURLConnection open(String pathAndQuery, String method, int readTimeoutMs) throws IOException {
        List<String> hs = hosts();
        if (hs.isEmpty()) throw new IOException("not paired");
        IOException last = null;
        int start = Math.min(preferred, hs.size() - 1);
        for (int i = 0; i < hs.size(); i++) {
            int idx = (start + i) % hs.size();
            HttpsURLConnection c = null;
            try {
                c = (HttpsURLConnection) new URL("https://" + hs.get(idx) + ":" + port() + pathAndQuery).openConnection();
                c.setSSLSocketFactory(factory());
                c.setHostnameVerifier(Tls.ANY_HOST);
                c.setConnectTimeout(3000);
                c.setReadTimeout(readTimeoutMs);
                c.setUseCaches(false);
                c.setRequestMethod(method);
                c.setRequestProperty("Authorization", "Bearer " + token());
                c.setRequestProperty("X-PhoneBox-Device", deviceId());
                c.setRequestProperty("X-PhoneBox-Model", model());
                c.setRequestProperty("Accept-Encoding", "identity");
                if ("POST".equals(method)) {
                    c.setDoOutput(true);
                    c.setFixedLengthStreamingMode(0);
                    c.connect();
                    c.getOutputStream().close();
                } else {
                    c.connect();
                }
                preferred = idx;
                return c;
            } catch (IOException e) {
                last = e;
                if (c != null) c.disconnect();
            }
        }
        throw last;
    }

    /** GET returning the body as text; throws on anything but 200. */
    String getText(String path) throws IOException {
        HttpsURLConnection c = open(path, "GET", 8000);
        try {
            int code = c.getResponseCode();
            if (code != 200) throw new IOException("HTTP " + code);
            return new String(readAll(c.getInputStream(), 2 * 1024 * 1024), "UTF-8");
        } finally {
            c.disconnect();
        }
    }

    /** GET returning the raw bytes, or null for 404 (e.g. no album art). */
    byte[] getBytes(String path, int limit) throws IOException {
        HttpsURLConnection c = open(path, "GET", 8000);
        try {
            int code = c.getResponseCode();
            if (code == 404) return null;
            if (code != 200) throw new IOException("HTTP " + code);
            return readAll(c.getInputStream(), limit);
        } finally {
            c.disconnect();
        }
    }

    int post(String path) throws IOException {
        HttpsURLConnection c = open(path, "POST", 8000);
        try {
            return c.getResponseCode();
        } finally {
            c.disconnect();
        }
    }

    static byte[] readAll(InputStream in, int limit) throws IOException {
        try {
            ByteArrayOutputStream out = new ByteArrayOutputStream();
            byte[] buf = new byte[8192];
            int n;
            while ((n = in.read(buf)) > 0) {
                out.write(buf, 0, n);
                if (out.size() > limit) throw new IOException("answer too large");
            }
            return out.toByteArray();
        } finally {
            in.close();
        }
    }

    // ------------------------------------------------------------------ pairing

    /** Why pairing failed, in words for the screen. */
    static final class PairException extends Exception {
        PairException(String message) { super(message); }
    }

    /**
     * Reads the certificate fingerprint of an agent for manual pairing (address + port + code typed in). The user
     * compares its check code with the one the computer shows before anything is sent.
     */
    static String probeFingerprint(String host, int port) throws PairException {
        String[] seen = new String[1];
        HttpsURLConnection c = null;
        try {
            c = (HttpsURLConnection) new URL("https://" + host + ":" + port + "/api/state").openConnection();
            c.setSSLSocketFactory(Tls.recording(seen));
            c.setHostnameVerifier(Tls.ANY_HOST);
            c.setConnectTimeout(4000);
            c.setReadTimeout(4000);
            c.setRequestProperty("Accept-Encoding", "identity");
            c.getResponseCode(); // 403 without the key; only the handshake matters
        } catch (javax.net.ssl.SSLHandshakeException e) {
            if (seen[0] == null) throw new PairException(tlsProblem(e));
        } catch (IOException e) {
            if (seen[0] == null) throw new PairException("Can't reach " + host + ":" + port + ". Is Wi-Fi access turned on in PhoneBox's settings, and are both on the same network?");
        } finally {
            if (c != null) c.disconnect();
        }
        if (seen[0] == null) throw new PairException("No certificate from " + host + ":" + port);
        return seen[0];
    }

    /** Trades a one-time pairing code for the Wi-Fi key, trusting only the given certificate. pcName null = ask the agent. */
    void claim(String pcName, String fingerprint, int port, List<String> hosts, String code) throws PairException {
        SSLSocketFactory pinned = Tls.pinned(fingerprint);
        String label = pcName != null ? pcName : "the computer";
        String problem = "Can't reach " + label + ". Is Wi-Fi access turned on in PhoneBox's settings, and are both on the same network?";
        for (String host : hosts) {
            HttpsURLConnection c = null;
            try {
                c = (HttpsURLConnection) new URL("https://" + host + ":" + port + "/api/pair/claim").openConnection();
                c.setSSLSocketFactory(pinned);
                c.setHostnameVerifier(Tls.ANY_HOST);
                c.setConnectTimeout(4000);
                c.setReadTimeout(8000);
                c.setRequestMethod("POST");
                c.setDoOutput(true);
                c.setRequestProperty("Content-Type", "application/json");
                c.setRequestProperty("X-PhoneBox-Model", model());
                c.setRequestProperty("Accept-Encoding", "identity");
                byte[] body = new JSONObject().put("code", code).toString().getBytes("UTF-8");
                c.setFixedLengthStreamingMode(body.length);
                OutputStream os = c.getOutputStream();
                os.write(body);
                os.close();
                int status = c.getResponseCode();
                if (status == 403) throw new PairException("The computer refused the code. It may have expired (codes last a few minutes) or been used already: start pairing again on the computer.");
                if (status != 200) { problem = label + " answered HTTP " + status + "."; continue; }
                JSONObject j = new JSONObject(new String(readAll(c.getInputStream(), 64 * 1024), "UTF-8"));
                if (!fingerprint.equalsIgnoreCase(j.optString("fingerprint"))) throw new PairException("The certificate changed while pairing. Try again.");
                List<String> got = new ArrayList<String>();
                JSONArray a = j.optJSONArray("hosts");
                if (a != null) for (int i = 0; i < a.length(); i++) if (PairLink.isLocalAddress(a.optString(i))) got.add(a.optString(i));
                // the address that just worked goes first
                List<String> ordered = new ArrayList<String>();
                ordered.add(host);
                for (String h : got) if (!ordered.contains(h)) ordered.add(h);
                for (String h : hosts) if (!ordered.contains(h)) ordered.add(h);
                String name = pcName != null ? pcName : j.optString("pc", host);
                save(name, fingerprint, j.optInt("port", port), ordered, j.getString("token"));
                return;
            } catch (PairException e) {
                throw e;
            } catch (javax.net.ssl.SSLHandshakeException e) {
                problem = tlsProblem(e);
            } catch (Exception e) {
                // try the next address
            } finally {
                if (c != null) c.disconnect();
            }
        }
        throw new PairException(problem);
    }

    static String tlsProblem(Exception e) {
        String m = String.valueOf(e.getMessage());
        if (m.contains("does not match")) return "The computer's certificate does not match the pairing link. Make sure the link comes from your computer.";
        return "Secure connection failed (" + m + "). This tablet's Android may not support the computer's encryption settings.";
    }
}
