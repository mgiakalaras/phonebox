package net.oxog.phonebox.lite;

import java.io.UnsupportedEncodingException;
import java.net.URLDecoder;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * The pairing link the computer's settings page shows ("Pair a phone over Wi-Fi"):
 * https://ersinkoc.github.io/phonebox/pair/#v=1&amp;pc=…&amp;fp=…&amp;port=…&amp;h=…&amp;c=… (data in the fragment) or
 * phonebox://pair?v=1&amp;… . Plain Java so it can be tested off the device.
 */
final class PairLink {
    final String pc;
    final String fingerprint;
    final int port;
    final List<String> hosts;
    final String code;

    PairLink(String pc, String fingerprint, int port, List<String> hosts, String code) {
        this.pc = pc;
        this.fingerprint = fingerprint;
        this.port = port;
        this.hosts = hosts;
        this.code = code;
    }

    /** Only the addresses the agent offers: private IPv4 (10/8, 172.16/12, 192.168/16) and Tailscale (100.64/10). */
    static boolean isLocalAddress(String host) {
        if (host == null) return false;
        String[] p = host.split("\\.", -1);
        if (p.length != 4) return false;
        int[] b = new int[4];
        for (int i = 0; i < 4; i++) {
            if (p[i].length() < 1 || p[i].length() > 3) return false;
            for (int k = 0; k < p[i].length(); k++) if (!Character.isDigit(p[i].charAt(k))) return false;
            b[i] = Integer.parseInt(p[i]);
            if (b[i] > 255) return false;
        }
        return b[0] == 10 || (b[0] == 172 && b[1] >= 16 && b[1] <= 31) || (b[0] == 192 && b[1] == 168)
            || (b[0] == 100 && b[1] >= 64 && b[1] <= 127);
    }

    static boolean isCode(String code) {
        if (code == null || code.length() < 16 || code.length() > 64) return false;
        for (int i = 0; i < code.length(); i++) {
            char ch = code.charAt(i);
            boolean ok = (ch >= 'A' && ch <= 'Z') || (ch >= 'a' && ch <= 'z') || (ch >= '0' && ch <= '9') || ch == '_' || ch == '-';
            if (!ok) return false;
        }
        return true;
    }

    static boolean isFingerprint(String fp) {
        if (fp == null || fp.length() != 64) return false;
        for (int i = 0; i < 64; i++) if (Character.digit(fp.charAt(i), 16) < 0) return false;
        return true;
    }

    /** Parses a link (whitespace around it is ignored); anything malformed returns null. */
    static PairLink parse(String text) {
        if (text == null) return null;
        String s = text.trim();
        // the link may come inside other text (an e-mail, a QR scanner's result)
        int at = s.indexOf("https://ersinkoc.github.io/phonebox/pair");
        if (at < 0) at = s.indexOf("phonebox://pair");
        if (at > 0) s = s.substring(at);
        int end = 0;
        while (end < s.length() && !Character.isWhitespace(s.charAt(end))) end++;
        s = s.substring(0, end);
        String raw;
        if (s.startsWith("https://ersinkoc.github.io/phonebox/pair")) {
            int i = s.indexOf('#');
            if (i < 0) return null;
            raw = s.substring(i + 1);
        } else if (s.startsWith("phonebox://pair")) {
            int i = s.indexOf('?');
            if (i < 0) return null;
            raw = s.substring(i + 1);
        } else {
            return null;
        }
        Map<String, String> q = new HashMap<String, String>();
        for (String part : raw.split("&")) {
            int i = part.indexOf('=');
            if (i <= 0) continue;
            q.put(part.substring(0, i), decode(part.substring(i + 1)));
        }
        if (!"1".equals(q.get("v"))) return null;
        String fp = q.get("fp") == null ? null : q.get("fp").toLowerCase(Locale.US);
        if (!isFingerprint(fp)) return null;
        int port;
        try { port = Integer.parseInt(q.get("port")); } catch (Exception e) { return null; }
        if (port < 1 || port > 65535) return null;
        String code = q.get("c");
        if (!isCode(code)) return null;
        List<String> hosts = new ArrayList<String>();
        String h = q.get("h") == null ? "" : q.get("h");
        for (String one : h.split(",")) {
            String t = one.trim();
            if (isLocalAddress(t) && hosts.size() < 8) hosts.add(t);
        }
        if (hosts.isEmpty()) return null;
        StringBuilder pc = new StringBuilder();
        String name = q.get("pc") == null ? "" : q.get("pc");
        for (int i = 0; i < name.length() && pc.length() < 64; i++) if (name.charAt(i) >= ' ') pc.append(name.charAt(i));
        String pcName = pc.toString().trim().length() == 0 ? "your computer" : pc.toString().trim();
        return new PairLink(pcName, fp, port, hosts, code);
    }

    private static String decode(String s) {
        try {
            // URLDecoder turns '+' into a space; the link escapes with %20, so keep a literal '+'
            return URLDecoder.decode(s.replace("+", "%2B"), "UTF-8");
        } catch (UnsupportedEncodingException | IllegalArgumentException e) {
            return s;
        }
    }
}
