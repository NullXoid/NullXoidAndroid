package com.nullxoid.android.models;

import com.nullxoid.android.models.shared.ModelCatalog;
import org.junit.Test;
import java.io.*;
import java.net.*;
import java.security.cert.Certificate;
import java.util.*;
import java.util.concurrent.atomic.AtomicBoolean;
import javax.net.ssl.HttpsURLConnection;
import static org.junit.Assert.*;

public final class TransportPolicyTest {
    private static final ModelCatalog.Artifact MODEL = ModelCatalog.MODELS.get(0);
    private static final String CDN = "https://cas-bridge.xethub.hf.co/xet-bridge-us/opaque?sig=synthetic";

    @Test public void catalogIncludesBothNewArtifactsAndStoresLargeFileSizesAsLongs() {
        assertEquals(2, ModelCatalog.VERSION);
        assertEquals(4, ModelCatalog.MODELS.size());
        assertEquals(2481831936L, ModelCatalog.byId("gemma-4-e2b-it").bytes);
        assertEquals(977184032L, ModelCatalog.byId("qwen3-1-7b-int4").bytes);
        for (ModelCatalog.Artifact item : ModelCatalog.MODELS) {
            assertSame(item, ModelCatalog.byDigest(item.sha256));
            assertTrue(PinnedTransport.allowed(PinnedTransport.origin(item), item));
            assertEquals(item.bytes, new TransferStore.Spec(item.bytes, item.sha256).bytes);
        }
    }

    @Test public void immutablePublisherPathAndOnlyExplicitHttpsHostsAreAllowed() {
        assertTrue(PinnedTransport.allowed(PinnedTransport.origin(MODEL), MODEL));
        assertTrue(PinnedTransport.allowed(URI.create(CDN), MODEL));
        for (String bad : new String[]{"http://cdn-lfs.hf.co/path", "https://cdn-lfs.hf.co.evil.test/f",
                "https://cdn-lfs.hf.co:444/f", "https://user@cdn-lfs.hf.co/f", "https://cdn-lfs.hf.co/f#secret",
                "https://127.0.0.1/f", "https://huggingface.co/models", "https://huggingface.co/other/resolve/main/weights",
                "https://cdn-lfs.hf.co/a/../f", "https://example.com/path", "file:///weights"}) {
            assertFalse(bad,PinnedTransport.allowed(URI.create(bad),MODEL));
        }
        assertFalse(PinnedTransport.allowed(PinnedTransport.origin(ModelCatalog.MODELS.get(1)),MODEL));
    }
    @Test public void rejectsLocalAndNonPublicNetworkAddresses() throws Exception {
        for (String ip : new String[]{"127.0.0.1","10.1.2.3","192.168.1.1","172.31.1.1","169.254.1.2",
                "0.1.2.3","100.64.1.2","198.18.0.1","::1","fe80::1","fc01::2","fd00::1", "224.0.0.1","240.0.0.1"}) {
            assertFalse(ip,PinnedTransport.publicAddress(InetAddress.getByName(ip)));
        }
        assertTrue(PinnedTransport.publicAddress(InetAddress.getByName("8.8.8.8")));
    }
    private static final class Reply extends HttpsURLConnection {
        final int status; final String redirect;
        boolean closed;
        Reply(int status, String redirect) throws Exception {
            super(new URI("https://huggingface.co/").toURL());
            this.status = status; this.redirect = redirect;
        }
        public int getResponseCode() { return status; }
        public String getHeaderField(String key) { return "Location".equals(key) ? redirect : null; }
        public InputStream getInputStream() { return new ByteArrayInputStream(new byte[]{4,5,6}); }
        public boolean usingProxy() { return false; }
        public void disconnect() { closed = true; }
        public void connect() {}
        public String getCipherSuite() { return "synthetic"; }
        public Certificate[] getLocalCertificates() { return null; }
        public Certificate[] getServerCertificates() { return null; }
    }
    private static final class Network implements PinnedTransport.Network {
        final List<URI> opened = new ArrayList<>();
        final Queue<Reply> replies = new ArrayDeque<>();
        String addr = "8.8.8.8";
        Network(Reply... replies) { this.replies.addAll(Arrays.asList(replies)); }
        public InetAddress[] resolve(String host) throws IOException { return new InetAddress[]{InetAddress.getByName(addr)}; }
        public HttpsURLConnection connect(URI uri) {
            opened.add(uri);
            Reply next = replies.poll();
            if (next == null) throw new AssertionError("Unexpected connection");
            return next;
        }
    }
    @Test public void credentialAppearsOnlyOnInitialRequestEvenThroughSameOriginRedirect() throws Exception {
        String sameOrigin = PinnedTransport.origin(MODEL) + "?download=true";
        Reply hub = new Reply(302,sameOrigin), mirror = new Reply(307,CDN), bytes = new Reply(206,null);
        Network network = new Network(hub,mirror,bytes);
        char[] token = "hf_SyntheticTestOnly".toCharArray();
        try (PinnedTransport p = new PinnedTransport(MODEL,token,new AtomicBoolean(),network);
             TransferStore.Response r = p.open(12,"\"same\"")) {
            assertEquals(206,r.status());
            assertEquals(Arrays.asList(PinnedTransport.origin(MODEL),URI.create(sameOrigin),URI.create(CDN)), network.opened);
            assertEquals("Bearer hf_SyntheticTestOnly",hub.getRequestProperty("Authorization"));
            assertNull(mirror.getRequestProperty("Authorization"));
            assertNull(bytes.getRequestProperty("Authorization"));
            for (Reply c : Arrays.asList(hub,mirror,bytes)) {
                assertEquals("bytes=12-",c.getRequestProperty("Range"));
                assertEquals("\"same\"",c.getRequestProperty("If-Range"));
                assertEquals("identity",c.getRequestProperty("Accept-Encoding"));
                assertFalse(c.getInstanceFollowRedirects());
                assertFalse(c.getUseCaches());
            }
        }
        for (char c : token) assertEquals('\0',c);
        assertTrue(hub.closed && mirror.closed && bytes.closed);
    }
    @Test public void disallowedRedirectAndPrivateDnsFailBeforeOpeningTarget() throws Exception {
        for (String location : new String[]{"http://cdn-lfs.hf.co/f","https://not-approved.test/f",
                "https://huggingface.co/other/model", "https://bad host/", "https://name@cdn-lfs.hf.co/f"}) {
            Reply hub = new Reply(302,location);
            Network net = new Network(hub);
            try (PinnedTransport p = new PinnedTransport(MODEL,new char[0],new AtomicBoolean(),net)) {
                assertThrows(TransferStore.Problem.class, () -> p.open(0,null));
            }
            assertEquals(1,net.opened.size()); assertTrue(hub.closed);
        }
        Network privateDns = new Network(); privateDns.addr = "10.1.1.3";
        try (PinnedTransport p = new PinnedTransport(MODEL,new char[0],new AtomicBoolean(),privateDns)) {
            assertThrows(TransferStore.Problem.class, () -> p.open(0,null));
        }
        assertTrue(privateDns.opened.isEmpty());
    }
    @Test public void redirectLoopBoundAndPauseBeforeRequest() throws Exception {
        Reply[] loop = new Reply[6];
        for (int i = 0; i < loop.length; i++) loop[i] = new Reply(302,CDN);
        Network n = new Network(loop);
        try (PinnedTransport p = new PinnedTransport(MODEL,new char[0],new AtomicBoolean(),n)) {
            assertThrows(TransferStore.Problem.class, () -> p.open(0,null));
        }
        assertEquals(6,n.opened.size());
        Network none = new Network();
        try (PinnedTransport p = new PinnedTransport(MODEL,new char[0],new AtomicBoolean(true),none)) {
            assertThrows(TransferStore.Paused.class, () -> p.open(0,null));
        }
        assertTrue(none.opened.isEmpty());
    }
    @Test public void tokensRejectHeaderInjectionAndInvalidFormats() {
        assertTrue(PinnedTransport.validToken(new char[0]));
        assertTrue(PinnedTransport.validToken("hf_SyntheticReadToken123".toCharArray()));
        for (String s : Arrays.asList("abc","Bearer hf_example","hf_short","hf_token\r\nInjected","hf_bad token",
                "hf_" + new String(new char[201]).replace('\0','q'))) {
            assertFalse(PinnedTransport.validToken(s.toCharArray()));
        }
    }
    @Test public void persistedDeliveryBindsRevisionAndDigestAndExpiresOnTimeOrReboot() {
        Delivery delivery = new Delivery("example.edge",MODEL,8,5000);
        Delivery decoded = Delivery.decode(delivery.encode());
        assertNotNull(decoded); assertSame(MODEL,decoded.model);
        assertEquals("example.edge",decoded.recipient);
        assertTrue(decoded.active(8,5000)); assertTrue(decoded.active(8,5000+Delivery.TTL_MS-1));
        assertFalse(decoded.active(9,5000)); assertFalse(decoded.active(8,4999));
        assertFalse(decoded.active(8,5000+Delivery.TTL_MS)); assertFalse(decoded.active(-1,5000));
        for (Object invalid : Arrays.asList(null,42,"bad",delivery.encode().replace(MODEL.sha256,"no"),
                delivery.encode().replace(MODEL.revision,"main"),delivery.encode().replace(MODEL.id,"../escape"),
                delivery.encode().replace("|8|","|unknown|"))) {
            assertNull(Delivery.decode(invalid));
        }
    }
}
