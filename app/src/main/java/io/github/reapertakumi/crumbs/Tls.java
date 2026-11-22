package io.github.reapertakumi.crumbs;

import android.content.Context;
import android.net.http.SslCertificate;
import android.os.Build;
import android.os.Bundle;

import java.io.ByteArrayInputStream;
import java.security.KeyStore;
import java.security.MessageDigest;
import java.security.cert.Certificate;
import java.security.cert.CertificateException;
import java.security.cert.CertificateFactory;
import java.security.cert.X509Certificate;
import java.util.HashMap;
import java.util.Map;

import javax.net.ssl.HostnameVerifier;
import javax.net.ssl.HttpsURLConnection;
import javax.net.ssl.SSLContext;
import javax.net.ssl.SSLSocketFactory;
import javax.net.ssl.TrustManager;
import javax.net.ssl.TrustManagerFactory;
import javax.net.ssl.X509TrustManager;

/**
 * HTTPS for a Pi with a self-signed certificate. Certificates the phone already
 * trusts just work. Otherwise you are asked once to trust the Pi's certificate,
 * and from then on exactly that certificate (by its SHA-256 fingerprint) is accepted.
 */
final class Tls {
    private Tls() {}

    /** Thrown when the server's certificate isn't trusted yet; carries what to show the user. */
    static final class Untrusted extends CertificateException {
        final String host, fingerprint;
        Untrusted(String host, String fingerprint) {
            super("untrusted certificate");
            this.host = host;
            this.fingerprint = fingerprint;
        }
    }

    static String pinned(Context c, String host) { return Prefs.p(c).getString("pin:" + host, ""); }

    static void pin(Context c, String host, String fp) {
        Prefs.p(c).edit().putString("pin:" + host, fp).apply();
        factories.clear();
    }

    static String fingerprint(Certificate cert) {
        try {
            byte[] d = MessageDigest.getInstance("SHA-256").digest(cert.getEncoded());
            StringBuilder s = new StringBuilder();
            for (int i = 0; i < d.length; i++) {
                if (i > 0) s.append(':');
                s.append(String.format("%02X", d[i]));
            }
            return s.toString();
        } catch (Exception e) {
            return "";
        }
    }

    /** The fingerprint of a certificate the web view complains about. */
    @SuppressWarnings("deprecation")
    static String fingerprint(SslCertificate sc) {
        try {
            if (sc == null) return "";
            if (Build.VERSION.SDK_INT >= 29 && sc.getX509Certificate() != null) {
                return fingerprint(sc.getX509Certificate());
            }
            Bundle b = SslCertificate.saveState(sc);
            byte[] raw = b.getByteArray("x509-certificate");
            if (raw == null) return "";
            Certificate c = CertificateFactory.getInstance("X.509").generateCertificate(new ByteArrayInputStream(raw));
            return fingerprint(c);
        } catch (Exception e) {
            return "";
        }
    }

    /** Short form for people: the first 8 bytes. */
    static String shortFp(String fp) {
        return fp.length() > 23 ? fp.substring(0, 23) + "…" : fp;
    }

    /** Finds an Untrusted somewhere in an exception's causes. */
    static Untrusted untrusted(Throwable t) {
        for (int i = 0; t != null && i < 8; i++, t = t.getCause()) {
            if (t instanceof Untrusted) return (Untrusted) t;
        }
        return null;
    }

    private static final Map<String, SSLSocketFactory> factories = new HashMap<>();
    private static X509TrustManager system;

    private static synchronized X509TrustManager system() throws Exception {
        if (system == null) {
            TrustManagerFactory f = TrustManagerFactory.getInstance(TrustManagerFactory.getDefaultAlgorithm());
            f.init((KeyStore) null);
            for (TrustManager t : f.getTrustManagers()) if (t instanceof X509TrustManager) system = (X509TrustManager) t;
        }
        return system;
    }

    /** Sets up an https connection to the Crumbs server with the trust rules above. */
    static void apply(Context c, HttpsURLConnection con) {
        String host = con.getURL().getHost();
        String pin = pinned(c, host);
        try {
            SSLSocketFactory f;
            synchronized (factories) {
                f = factories.get(host + "|" + pin);
                if (f == null) {
                    X509TrustManager sys = system();
                    X509TrustManager tm = new X509TrustManager() {
                        @Override public void checkClientTrusted(X509Certificate[] ch, String a) throws CertificateException {
                            sys.checkClientTrusted(ch, a);
                        }
                        @Override public void checkServerTrusted(X509Certificate[] ch, String a) throws CertificateException {
                            try {
                                sys.checkServerTrusted(ch, a);
                            } catch (CertificateException e) {
                                String fp = ch.length > 0 ? fingerprint(ch[0]) : "";
                                if (!pin.isEmpty() && pin.equals(fp)) return;
                                throw new Untrusted(host, fp);
                            }
                        }
                        @Override public X509Certificate[] getAcceptedIssuers() { return sys.getAcceptedIssuers(); }
                    };
                    SSLContext ctx = SSLContext.getInstance("TLS");
                    ctx.init(null, new TrustManager[]{tm}, null);
                    f = ctx.getSocketFactory();
                    factories.put(host + "|" + pin, f);
                }
            }
            con.setSSLSocketFactory(f);
            if (!pin.isEmpty()) {
                HostnameVerifier def = HttpsURLConnection.getDefaultHostnameVerifier();
                con.setHostnameVerifier((h, session) -> {
                    if (def.verify(h, session)) return true;
                    try {
                        return pin.equals(fingerprint(session.getPeerCertificates()[0]));
                    } catch (Exception e) {
                        return false;
                    }
                });
            }
        } catch (Exception ignored) {
            // fall back to the phone's normal rules
        }
    }
}
