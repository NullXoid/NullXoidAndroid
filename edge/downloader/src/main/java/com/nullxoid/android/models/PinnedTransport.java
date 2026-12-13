package com.nullxoid.android.models;

import com.nullxoid.android.models.shared.ModelCatalog;
import java.io.IOException;
import java.io.InputStream;
import java.net.InetAddress;
import java.net.URI;
import java.net.URISyntaxException;
import java.util.Arrays;
import java.util.HashSet;
import java.util.Set;
import java.util.concurrent.atomic.AtomicBoolean;
import javax.net.ssl.HttpsURLConnection;

/** GET only, starting at an immutable publisher artifact. Never uses an incoming Intent URL. */
final class PinnedTransport implements TransferStore.Source, AutoCloseable {
    private static final String HUB = "huggingface.co";
    // The Hub lists its CDN hostnames at https://huggingface.co/.well-known/meta.json .
    // Its documented Xet migration also uses cas-bridge.xethub.hf.co.
    private static final Set<String> DELIVERY = new HashSet<>(Arrays.asList(
        "cdn-lfs.hf.co", "cdn-lfs-us-1.hf.co", "cdn-lfs-eu-1.hf.co",
        "cas-bridge.xethub.hf.co", "transfer.xethub.hf.co", "transfer.xethub-eu.hf.co",
        "aws.cdn.hf.co", "us.aws.cdn.hf.co", "us-east-1.aws.cdn.hf.co", "us-west-2.aws.cdn.hf.co",
        "eu-west-3.aws.cdn.hf.co", "ap-southeast-1.aws.cdn.hf.co", "us.gcp.cdn.hf.co",
        "us-east1.us.gcp.cdn.hf.co", "us-central1.us.gcp.cdn.hf.co", "us-west4.us.gcp.cdn.hf.co",
        "europe-west4.us.gcp.cdn.hf.co", "asia-southeast1.us.gcp.cdn.hf.co"
    ));
    private final ModelCatalog.Artifact artifact;
    private final char[] token;
    private final AtomicBoolean pause;
    interface Network {
        InetAddress[] resolve(String host) throws IOException;
        HttpsURLConnection connect(URI uri) throws IOException;
    }
    private static final Network NETWORK = new Network() {
        public InetAddress[] resolve(String host) throws IOException { return InetAddress.getAllByName(host); }
        public HttpsURLConnection connect(URI uri) throws IOException {
            return (HttpsURLConnection) uri.toURL().openConnection();
        }
    };
    private final Network network;
    private volatile HttpsURLConnection active;

    PinnedTransport(ModelCatalog.Artifact artifact, char[] token, AtomicBoolean pause) {
        this(artifact, token, pause, NETWORK);
    }
    PinnedTransport(ModelCatalog.Artifact artifact, char[] token, AtomicBoolean pause, Network network) {
        if (artifact == null || ModelCatalog.byId(artifact.id) != artifact) throw new IllegalArgumentException();
        this.artifact = artifact;
        this.token = token;
        this.pause = pause;
        this.network = network;
    }
    static URI origin(ModelCatalog.Artifact a) {
        return URI.create("https://" + HUB + "/" + a.repository + "/resolve/" + a.revision + "/" + a.filename);
    }
    static boolean allowed(URI uri, ModelCatalog.Artifact a) {
        if (uri == null || !"https".equals(uri.getScheme()) || uri.getHost() == null
                || uri.getRawUserInfo() != null || uri.getRawFragment() != null
                || (uri.getPort() != -1 && uri.getPort() != 443) || !uri.equals(uri.normalize())
                || uri.toASCIIString().length() > 16384) return false;
        String host = uri.getHost();
        if (DELIVERY.contains(host)) return true;
        String path = uri.getRawPath();
        String cache = "/api/resolve-cache/models/" + a.repository + "/" + a.revision + "/" + a.filename;
        return HUB.equals(host) && (origin(a).getRawPath().equals(path) || cache.equals(path));
    }
    static boolean attachToken(URI uri, ModelCatalog.Artifact a, int hop) {
        return hop == 0 && origin(a).equals(uri);
    }
    static boolean validToken(char[] token) {
        if (token.length == 0) return true;
        if (token.length < 11 || token.length > 203 || token[0] != 'h' || token[1] != 'f' || token[2] != '_') return false;
        for (int i = 3; i < token.length; i++) {
            char c = token[i];
            if (!(c >= 'a' && c <= 'z' || c >= 'A' && c <= 'Z' || c >= '0' && c <= '9')) return false;
        }
        return true;
    }
    static boolean publicAddress(InetAddress address) {
        if (address.isLoopbackAddress() || address.isAnyLocalAddress() || address.isLinkLocalAddress()
                || address.isSiteLocalAddress() || address.isMulticastAddress()) return false;
        byte[] ip = address.getAddress();
        if (ip.length == 16) return (ip[0] & 0xfe) != 0xfc;
        int first = ip[0] & 255, second = ip[1] & 255;
        return first != 0 && first < 224 && !(first == 100 && second >= 64 && second <= 127)
                && !(first == 198 && (second == 18 || second == 19));
    }
    private boolean redirect(int code) {
        return code == 301 || code == 302 || code == 303 || code == 307 || code == 308;
    }
    void interrupt() {
        HttpsURLConnection connection = active;
        if (connection != null) connection.disconnect();
    }
    @Override public void close() {
        synchronized (token) { Arrays.fill(token, '\0'); }
        interrupt();
    }
    @Override public TransferStore.Response open(long offset, String validator) throws IOException {
        URI target = origin(artifact);
        for (int hop = 0; hop <= 5; hop++) {
            if (pause.get()) throw new TransferStore.Paused();
            if (!allowed(target, artifact)) throw new TransferStore.Problem("The publisher redirected outside the approved model hosts.");
            for (InetAddress addr : network.resolve(target.getHost())) {
                if (!publicAddress(addr)) throw new TransferStore.Problem("The publisher hostname resolved to a private network.");
            }
            HttpsURLConnection connection = network.connect(target);
            active = connection;
            boolean handedOff = false;
            try {
                if (pause.get()) throw new TransferStore.Paused();
                connection.setInstanceFollowRedirects(false);
                connection.setUseCaches(false);
                connection.setConnectTimeout(15000);
                connection.setReadTimeout(20000);
                connection.setRequestProperty("Accept-Encoding", "identity");
                if (offset > 0) {
                    connection.setRequestProperty("Range", "bytes=" + offset + "-");
                    connection.setRequestProperty("If-Range", validator);
                }
                if (token.length > 0 && attachToken(target, artifact, hop)) {
                    synchronized (token) {
                        if (pause.get()) throw new TransferStore.Paused();
                        connection.setRequestProperty("Authorization", "Bearer " + new String(token));
                    }
                }
                int status = connection.getResponseCode();
                if (redirect(status)) {
                    String next = connection.getHeaderField("Location");
                    if (next == null || next.length() > 16384) throw new TransferStore.Problem("Incomplete publisher redirect.");
                    try { target = target.resolve(new URI(next)); }
                    catch (URISyntaxException | IllegalArgumentException malformed) {
                        throw new TransferStore.Problem("Invalid publisher redirect.");
                    }
                    continue;
                }
                handedOff = true;
                return new TransferStore.Response() {
                    @Override public int status() { return status; }
                    @Override public String header(String name) { return connection.getHeaderField(name); }
                    @Override public InputStream body() throws IOException { return connection.getInputStream(); }
                    @Override public void close() { connection.disconnect(); active = null; }
                };
            } finally {
                if (!handedOff) { connection.disconnect(); active = null; }
            }
        }
        throw new TransferStore.Problem("Too many publisher redirects.");
    }
}
