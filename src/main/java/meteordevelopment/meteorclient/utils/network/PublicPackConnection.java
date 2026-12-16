/*
 * This file is part of the Meteor Client distribution (https://github.com/MeteorDevelopment/meteor-client).
 * Copyright (c) Meteor Development.
 */

package meteordevelopment.meteorclient.utils.network;

import org.apache.hc.client5.http.DnsResolver;
import org.apache.hc.client5.http.classic.methods.HttpGet;
import org.apache.hc.client5.http.config.ConnectionConfig;
import org.apache.hc.client5.http.config.RequestConfig;
import org.apache.hc.client5.http.impl.classic.CloseableHttpClient;
import org.apache.hc.client5.http.impl.classic.HttpClients;
import org.apache.hc.client5.http.impl.io.PoolingHttpClientConnectionManagerBuilder;
import org.apache.hc.core5.http.ClassicHttpResponse;
import org.apache.hc.core5.http.Header;
import org.apache.hc.core5.util.Timeout;

import java.io.FilterInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.net.HttpURLConnection;
import java.net.InetAddress;
import java.net.Proxy;
import java.net.URI;
import java.net.URL;
import java.net.UnknownHostException;
import java.util.Arrays;
import java.util.List;
import java.util.Map;

/** An HTTP transport for the vanilla resource pack downloader, which retains its hash and size checks. */
public final class PublicPackConnection extends HttpURLConnection {
    private static final int MAX_REDIRECTS = 5;
    private static final CloseableHttpClient CLIENT = HttpClients.custom()
        .disableRedirectHandling()
        .disableCookieManagement()
        .disableAutomaticRetries()
        .setConnectionManager(PoolingHttpClientConnectionManagerBuilder.create()
            .setDnsResolver(new PublicDns())
            .setDefaultConnectionConfig(ConnectionConfig.custom()
                .setConnectTimeout(Timeout.ofSeconds(10)).setSocketTimeout(Timeout.ofSeconds(15)).build())
            .build())
        .setDefaultRequestConfig(RequestConfig.custom()
            .setConnectionRequestTimeout(Timeout.ofSeconds(10)).setResponseTimeout(Timeout.ofSeconds(15)).build())
        .build();

    private InputStream stream;
    private long contentLength = -1;
    private final CloseableHttpClient client;

    public PublicPackConnection(URL url, Proxy proxy) throws IOException {
        this(url, proxy, CLIENT);
    }

    // Package-private for exercising the HTTP path against a synthetic local server.
    PublicPackConnection(URL url, Proxy proxy, CloseableHttpClient client) throws IOException {
        super(url);
        if (proxy.type() != Proxy.Type.DIRECT) throw new IOException("Public pack checks require a direct connection");
        AssetNetworkPolicy.resourcePack(AssetNetworkPolicy.toUri(url));
        this.client = java.util.Objects.requireNonNull(client);
    }

    @Override
    public void connect() throws IOException {
        if (connected) return;
        URI uri = AssetNetworkPolicy.toUri(url);
        URI initial = uri;
        Map<String, List<String>> headers = getRequestProperties();
        boolean protectIdentity = PackRequestPrivacy.enabled();

        for (int hop = 0; hop <= MAX_REDIRECTS; hop++) {
            AssetNetworkPolicy.resourcePack(uri);
            HttpGet request = new HttpGet(uri);
            if (uri.getHost().equalsIgnoreCase(initial.getHost()) && uri.getScheme().equalsIgnoreCase(initial.getScheme())
                && uri.getPort() == initial.getPort()) {
                headers.forEach((name, values) -> {
                    if (PackRequestPrivacy.mayForward(name, protectIdentity)) values.forEach(value -> request.addHeader(name, value));
                });
            }
            ClassicHttpResponse response = client.executeOpen(null, request, null);
            boolean handedOff = false;
            try {
                int status = response.getCode();
                Header location = response.getFirstHeader("Location");
                if (location != null && (status == 301 || status == 302 || status == 303 || status == 307 || status == 308)) {
                    URI next;
                    try {
                        next = uri.resolve(location.getValue());
                    } catch (IllegalArgumentException invalid) {
                        throw new IOException("Invalid resource pack redirect");
                    }
                    if ("https".equalsIgnoreCase(uri.getScheme()) && !"https".equalsIgnoreCase(next.getScheme())) {
                        throw new IOException("Resource pack redirect downgrades HTTPS");
                    }
                    uri = next;
                    continue;
                }

                if (status != 200 || response.getEntity() == null) throw new IOException("Resource pack HTTP status " + status);
                contentLength = response.getEntity().getContentLength();
                stream = new FilterInputStream(response.getEntity().getContent()) {
                    @Override
                    public void close() throws IOException {
                        try {
                            request.cancel();
                            super.close();
                        } finally {
                            response.close();
                        }
                    }
                };
                connected = true;
                handedOff = true;
                return;
            } finally {
                if (!handedOff) {
                    request.cancel();
                    response.close();
                }
            }
        }
        throw new IOException("Too many resource pack redirects");
    }

    @Override public InputStream getInputStream() throws IOException { connect(); return stream; }
    @Override public long getContentLengthLong() { return contentLength; }
    @Override public boolean usingProxy() { return false; }
    @Override public void disconnect() {
        if (stream != null) {
            try { stream.close(); }
            catch (IOException ignored) {}
        }
    }

    static final class PublicDns implements DnsResolver {
        @Override
        public InetAddress[] resolve(String host) throws UnknownHostException {
            InetAddress[] addresses = InetAddress.getAllByName(host);
            if (addresses.length == 0 || Arrays.stream(addresses).anyMatch(address -> !AssetNetworkPolicy.isPublic(address))) {
                throw new UnknownHostException("Resource pack DNS returned a non-public address");
            }
            return addresses; // The HTTP connection operator connects to these exact addresses.
        }

        @Override
        public String resolveCanonicalHostname(String host) {
            return host;
        }
    }
}
