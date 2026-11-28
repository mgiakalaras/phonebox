package net.oxog.phonebox.lite;

import android.content.Context;

import java.io.IOException;
import java.io.InputStream;
import java.net.InetAddress;
import java.net.Socket;
import java.security.GeneralSecurityException;
import java.security.KeyStore;
import java.security.MessageDigest;
import java.security.SecureRandom;
import java.security.cert.CertificateException;
import java.security.cert.CertificateFactory;
import java.security.cert.X509Certificate;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Locale;

import javax.net.ssl.HostnameVerifier;
import javax.net.ssl.SSLContext;
import javax.net.ssl.SSLSession;
import javax.net.ssl.SSLSocket;
import javax.net.ssl.SSLSocketFactory;
import javax.net.ssl.TrustManager;
import javax.net.ssl.TrustManagerFactory;
import javax.net.ssl.X509TrustManager;

/**
 * TLS for Android 4.4. KitKat supports TLS 1.2 but leaves it switched off, and offers fewer cipher suites than it
 * could; every socket made here turns on TLS 1.2 / 1.1 and all reasonable suites the device has.
 *
 * The agent uses a self-signed certificate that is pinned by its SHA-256 fingerprint (same as the full app), so its
 * identity is the fingerprint, not a host name. Public sites (the weather) use the system roots plus a few bundled
 * roots that KitKat lacks (Let's Encrypt ISRG X1/X2, Google Trust Services, DigiCert G2).
 */
final class Tls {
    private Tls() {}

    /** Any host name: the agent is reached by IP address and its identity is the pinned certificate. */
    static final HostnameVerifier ANY_HOST = new HostnameVerifier() {
        @Override public boolean verify(String hostname, SSLSession session) { return true; }
    };

    static String sha256Hex(byte[] data) {
        try {
            byte[] d = MessageDigest.getInstance("SHA-256").digest(data);
            StringBuilder sb = new StringBuilder(d.length * 2);
            for (byte b : d) sb.append(String.format(Locale.US, "%02x", b & 0xff));
            return sb.toString();
        } catch (GeneralSecurityException e) {
            throw new IllegalStateException(e);
        }
    }

    /** "ABCD 1234": the start of a fingerprint, the same check the computer shows next to its pairing QR code. */
    static String check(String fingerprint) {
        if (fingerprint == null || fingerprint.length() < 8) return String.valueOf(fingerprint).toUpperCase(Locale.US);
        return (fingerprint.substring(0, 4) + " " + fingerprint.substring(4, 8)).toUpperCase(Locale.US);
    }

    /** Trusts exactly one certificate, by its SHA-256 fingerprint. */
    static SSLSocketFactory pinned(final String pin) {
        return build(new X509TrustManager() {
            @Override public void checkClientTrusted(X509Certificate[] chain, String authType) throws CertificateException {
                throw new CertificateException("no client certificates");
            }
            @Override public void checkServerTrusted(X509Certificate[] chain, String authType) throws CertificateException {
                if (chain == null || chain.length == 0) throw new CertificateException("no certificate");
                if (!sha256Hex(chain[0].getEncoded()).equalsIgnoreCase(pin))
                    throw new CertificateException("certificate does not match the paired computer");
            }
            @Override public X509Certificate[] getAcceptedIssuers() { return new X509Certificate[0]; }
        });
    }

    /**
     * Accepts any certificate and records its fingerprint in {@code seen[0]}. Only used to read the fingerprint for
     * manual pairing, which the user then compares with the check code on the computer; nothing is sent over it.
     */
    static SSLSocketFactory recording(final String[] seen) {
        return build(new X509TrustManager() {
            @Override public void checkClientTrusted(X509Certificate[] chain, String authType) throws CertificateException {
                throw new CertificateException("no client certificates");
            }
            @Override public void checkServerTrusted(X509Certificate[] chain, String authType) throws CertificateException {
                if (chain == null || chain.length == 0) throw new CertificateException("no certificate");
                seen[0] = sha256Hex(chain[0].getEncoded());
            }
            @Override public X509Certificate[] getAcceptedIssuers() { return new X509Certificate[0]; }
        });
    }

    private static SSLSocketFactory web;

    /** System roots, then the bundled ones. */
    static synchronized SSLSocketFactory publicWeb(Context context) {
        if (web != null) return web;
        final X509TrustManager system = trustManager(null);
        X509TrustManager extra = null;
        try {
            KeyStore ks = KeyStore.getInstance(KeyStore.getDefaultType());
            ks.load(null, null);
            CertificateFactory cf = CertificateFactory.getInstance("X.509");
            int[] roots = {
                R.raw.ca_isrg_root_x1, R.raw.ca_isrg_root_x2, R.raw.ca_gts_root_r1, R.raw.ca_gts_root_r3,
                R.raw.ca_gts_root_r4, R.raw.ca_digicert_global_root_g2,
            };
            for (int i = 0; i < roots.length; i++) {
                InputStream in = context.getResources().openRawResource(roots[i]);
                try {
                    ks.setCertificateEntry("root" + i, cf.generateCertificate(in));
                } catch (Exception ignored) {
                    // a root this device cannot read (e.g. an unsupported curve) is simply left out
                } finally {
                    try { in.close(); } catch (IOException ignored) {}
                }
            }
            extra = trustManager(ks);
        } catch (Exception ignored) {
        }
        final X509TrustManager bundled = extra;
        web = build(new X509TrustManager() {
            @Override public void checkClientTrusted(X509Certificate[] chain, String authType) throws CertificateException {
                throw new CertificateException("no client certificates");
            }
            @Override public void checkServerTrusted(X509Certificate[] chain, String authType) throws CertificateException {
                try {
                    if (system == null) throw new CertificateException("no system trust store");
                    system.checkServerTrusted(chain, authType);
                } catch (CertificateException e) {
                    if (bundled == null) throw e;
                    bundled.checkServerTrusted(chain, authType);
                }
            }
            @Override public X509Certificate[] getAcceptedIssuers() {
                return system != null ? system.getAcceptedIssuers() : new X509Certificate[0];
            }
        });
        return web;
    }

    private static X509TrustManager trustManager(KeyStore ks) {
        try {
            TrustManagerFactory f = TrustManagerFactory.getInstance(TrustManagerFactory.getDefaultAlgorithm());
            f.init(ks);
            for (TrustManager t : f.getTrustManagers()) if (t instanceof X509TrustManager) return (X509TrustManager) t;
        } catch (Exception ignored) {
        }
        return null;
    }

    private static SSLSocketFactory build(X509TrustManager tm) {
        try {
            SSLContext ctx;
            try {
                ctx = SSLContext.getInstance("TLSv1.2");
            } catch (GeneralSecurityException e) {
                ctx = SSLContext.getInstance("TLS");
            }
            ctx.init(null, new TrustManager[] { tm }, new SecureRandom());
            return new Modern(ctx.getSocketFactory());
        } catch (GeneralSecurityException e) {
            throw new IllegalStateException(e);
        }
    }

    /** Wraps a factory so every socket has TLS 1.2 / 1.1 and the device's reasonable cipher suites switched on. */
    static final class Modern extends SSLSocketFactory {
        private final SSLSocketFactory d;

        Modern(SSLSocketFactory delegate) { d = delegate; }

        private Socket on(Socket s) {
            if (s instanceof SSLSocket) {
                SSLSocket ss = (SSLSocket) s;
                List<String> supported = Arrays.asList(ss.getSupportedProtocols());
                List<String> want = new ArrayList<String>();
                for (String p : new String[] { "TLSv1.3", "TLSv1.2", "TLSv1.1", "TLSv1" }) if (supported.contains(p)) want.add(p);
                if (!want.isEmpty()) ss.setEnabledProtocols(want.toArray(new String[0]));
                List<String> suites = new ArrayList<String>();
                for (String c : ss.getSupportedCipherSuites()) {
                    String u = c.toUpperCase(Locale.US);
                    if (u.contains("NULL") || u.contains("ANON") || u.contains("EXPORT") || u.contains("RC4")
                        || u.contains("_DES_") || u.contains("3DES") || u.contains("MD5") || u.contains("SCSV")) continue;
                    suites.add(c);
                }
                if (!suites.isEmpty()) {
                    try { ss.setEnabledCipherSuites(suites.toArray(new String[0])); } catch (IllegalArgumentException ignored) {}
                }
            }
            return s;
        }

        @Override public String[] getDefaultCipherSuites() { return d.getDefaultCipherSuites(); }
        @Override public String[] getSupportedCipherSuites() { return d.getSupportedCipherSuites(); }
        @Override public Socket createSocket(Socket s, String host, int port, boolean autoClose) throws IOException {
            return on(d.createSocket(s, host, port, autoClose));
        }
        @Override public Socket createSocket(String host, int port) throws IOException { return on(d.createSocket(host, port)); }
        @Override public Socket createSocket(String host, int port, InetAddress localHost, int localPort) throws IOException {
            return on(d.createSocket(host, port, localHost, localPort));
        }
        @Override public Socket createSocket(InetAddress host, int port) throws IOException { return on(d.createSocket(host, port)); }
        @Override public Socket createSocket(InetAddress address, int port, InetAddress localAddress, int localPort) throws IOException {
            return on(d.createSocket(address, port, localAddress, localPort));
        }
    }
}
