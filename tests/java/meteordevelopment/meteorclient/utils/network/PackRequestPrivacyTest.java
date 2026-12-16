package meteordevelopment.meteorclient.utils.network;

import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;
import org.apache.hc.client5.http.DnsResolver;
import org.apache.hc.client5.http.impl.classic.HttpClients;
import org.apache.hc.client5.http.impl.io.PoolingHttpClientConnectionManagerBuilder;

import java.io.IOException;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.net.Proxy;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

public final class PackRequestPrivacyTest {
    public static void main(String[] args) throws Exception {
        // Only this test client's DNS resolver maps synthetic hosts to localhost.
        DnsResolver localDns = new DnsResolver() {
            public InetAddress[] resolve(String host) { return new InetAddress[] { InetAddress.ofLiteral("127.0.0.1") }; }
            public String resolveCanonicalHostname(String host) { return host; }
        };
        var observed = new ArrayList<Map<String, List<String>>>();
        var server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        server.createContext("/", exchange -> handle(exchange, observed, server.getAddress().getPort()));
        server.start();

        try (var client = HttpClients.custom().disableRedirectHandling().disableCookieManagement()
            .setConnectionManager(PoolingHttpClientConnectionManagerBuilder.create().setDnsResolver(localDns).build()).build()) {
            String base = "http://fixture.invalid:" + server.getAddress().getPort();

            PackRequestPrivacy.setEnabled(true);
            download(base + "/redirect", client);
            check(observed.size() == 2, "same-origin redirect reached");
            for (var headers : observed) {
                check(value(headers, "X-Minecraft-Username") == null, "username leaked");
                check(value(headers, "X-Minecraft-UUID") == null, "UUID leaked");
                check(value(headers, "Authorization") == null && value(headers, "Cookie") == null, "credentials leaked");
                check("26.4".equals(value(headers, "X-Minecraft-Version")), "version header was lost");
            }

            observed.clear();
            PackRequestPrivacy.setEnabled(false);
            download(base + "/sink", client);
            check("synthetic-user".equals(value(observed.getFirst(), "X-Minecraft-Username")), "disabled mode changed username header");
            check("synthetic-id".equals(value(observed.getFirst(), "X-Minecraft-UUID")), "disabled mode changed UUID header");

            observed.clear();
            PackRequestPrivacy.setEnabled(false);
            download(base + "/cross-host", client);
            check(observed.size() == 2, "cross-origin redirect reached");
            check(value(observed.getFirst(), "X-Minecraft-UUID") != null, "initial request lost identity");
            check(value(observed.getLast(), "X-Minecraft-UUID") == null, "identity crossed origins");
            check(value(observed.getLast(), "Authorization") == null, "authorization crossed origins");

            check(!PackRequestPrivacy.mayForward("x-MINECRAFT-uUiD", true), "header matching is not case insensitive");
            check(PackRequestPrivacy.mayForward("X-MiNeCrAfT-PaCk-FoRmAt", true), "safe header matching is not case insensitive");
        } finally {
            PackRequestPrivacy.setEnabled(false);
            server.stop(0);
        }
    }

    private static void download(String url, org.apache.hc.client5.http.impl.classic.CloseableHttpClient client) throws Exception {
        var connection = new PublicPackConnection(URI.create(url).toURL(), Proxy.NO_PROXY, client);
        connection.setRequestProperty("X-Minecraft-Username", "synthetic-user");
        connection.setRequestProperty("x-minecraft-uuid", "synthetic-id");
        connection.setRequestProperty("X-Minecraft-Version", "26.4");
        connection.setRequestProperty("Authorization", "synthetic-authorization");
        connection.setRequestProperty("Cookie", "synthetic-cookie");
        try (var response = connection.getInputStream()) {
            check("ok".equals(new String(response.readAllBytes(), StandardCharsets.UTF_8)), "download content changed");
        } finally {
            connection.disconnect();
        }
    }

    private static void handle(HttpExchange exchange, List<Map<String, List<String>>> observed, int port) throws IOException {
        observed.add(Map.copyOf(exchange.getRequestHeaders()));
        String path = exchange.getRequestURI().getPath();
        if (path.equals("/redirect") || path.equals("/cross-host")) {
            // A toggle after the first hop must not weaken an in-flight protected download.
            if (path.equals("/redirect")) PackRequestPrivacy.setEnabled(false);
            String location = path.equals("/redirect") ? "/sink" : "http://other.invalid:" + port + "/sink";
            exchange.getResponseHeaders().add("Location", location);
            exchange.sendResponseHeaders(302, -1);
        } else {
            byte[] body = "ok".getBytes(StandardCharsets.UTF_8);
            exchange.sendResponseHeaders(200, body.length);
            exchange.getResponseBody().write(body);
        }
        exchange.close();
    }

    private static String value(Map<String, List<String>> headers, String name) {
        return headers.entrySet().stream().filter(e -> e.getKey().equalsIgnoreCase(name))
            .map(e -> e.getValue().getFirst()).findFirst().orElse(null);
    }

    private static void check(boolean ok, String message) {
        if (!ok) throw new AssertionError(message);
    }
}
