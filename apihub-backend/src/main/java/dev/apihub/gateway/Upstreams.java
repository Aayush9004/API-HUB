package dev.apihub.gateway;

import jakarta.annotation.PreDestroy;
import java.io.IOException;
import java.net.*;
import java.util.Arrays;
import java.util.Locale;
import org.apache.hc.client5.http.DnsResolver;
import org.apache.hc.client5.http.config.*;
import org.apache.hc.client5.http.impl.classic.*;
import org.apache.hc.client5.http.impl.io.PoolingHttpClientConnectionManagerBuilder;
import org.apache.hc.core5.util.Timeout;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.web.server.ResponseStatusException;

@Service
public class Upstreams {
    private final String demoOrigin;
    private final CloseableHttpClient client;

    Upstreams(@Value("${apihub.demo-origin}") String configuredDemo) {
        URI demo = configuredDemo.isBlank() ? null : parse(configuredDemo);
        demoOrigin = demo == null ? "" : canonical(demo);
        String demoHost = demo == null ? "" : demo.getHost();
        // The connector receives the checked addresses directly, without a second DNS lookup.
        DnsResolver resolver = new DnsResolver() {
            @Override
            public InetAddress[] resolve(String host) throws UnknownHostException {
                InetAddress[] addresses = InetAddress.getAllByName(host);
                if (host.equalsIgnoreCase(demoHost)) return addresses;
                addresses = Arrays.stream(addresses).filter(Inet4Address.class::isInstance).toArray(InetAddress[]::new);
                if (addresses.length == 0 || Arrays.stream(addresses).anyMatch(address -> !isPublic(address))) {
                    throw new UnknownHostException("No permitted public IPv4 route to upstream");
                }
                return addresses;
            }

            @Override
            public String resolveCanonicalHostname(String host) {
                return host;
            }
        };
        var connections = PoolingHttpClientConnectionManagerBuilder.create()
                .setDnsResolver(resolver)
                .setDefaultConnectionConfig(ConnectionConfig.custom()
                        .setConnectTimeout(Timeout.ofSeconds(2)).setSocketTimeout(Timeout.ofSeconds(4)).build())
                .build();
        client = HttpClients.custom().setConnectionManager(connections)
                .setDefaultRequestConfig(RequestConfig.custom().setConnectionRequestTimeout(Timeout.ofSeconds(2))
                        .setResponseTimeout(Timeout.ofSeconds(4)).setHardCancellationEnabled(true).build())
                .disableRedirectHandling().disableAutomaticRetries().disableCookieManagement()
                .disableContentCompression().disableAuthCaching().build();
    }

    public String validateOrigin(String value) {
        URI uri = parse(value);
        String origin = canonical(uri);
        if (origin.equals(demoOrigin)) return origin;

        String host = uri.getHost().toLowerCase(Locale.ROOT);
        boolean demoHost = !demoOrigin.isBlank() && host.equals(URI.create(demoOrigin).getHost());
        if (demoHost || !uri.getScheme().equalsIgnoreCase("https") || (uri.getPort() != -1 && uri.getPort() != 443)
                || !host.matches("(?:[a-z0-9-]+\\.)+[a-z][a-z0-9-]*")) {
            throw invalid();
        }
        return origin;
    }

    public String demoOrigin() {
        return demoOrigin;
    }

    CloseableHttpClient client() {
        return client;
    }

    @PreDestroy
    void close() throws IOException {
        client.close();
    }

    private static URI parse(String value) {
        URI uri;
        try {
            uri = URI.create(value);
        } catch (IllegalArgumentException error) {
            throw invalid();
        }
        String scheme = uri.getScheme();
        if (scheme == null || !(scheme.equalsIgnoreCase("http") || scheme.equalsIgnoreCase("https"))
                || uri.getHost() == null || uri.getRawUserInfo() != null || uri.getRawQuery() != null
                || uri.getRawFragment() != null || uri.getPort() == 0 || uri.getPort() > 65535
                || !(uri.getRawPath().isEmpty() || uri.getRawPath().equals("/"))) {
            throw invalid();
        }
        return uri;
    }

    private static String canonical(URI uri) {
        return uri.getScheme().toLowerCase(Locale.ROOT) + "://" + uri.getHost().toLowerCase(Locale.ROOT)
                + (uri.getPort() == -1 ? "" : ":" + uri.getPort());
    }

    // The MVP connects only to public IPv4 origins. Reject mixed public/private DNS answers.
    static boolean isPublic(InetAddress address) {
        if (!(address instanceof Inet4Address)) return false;
        byte[] bytes = address.getAddress();
        int a = Byte.toUnsignedInt(bytes[0]);
        int b = Byte.toUnsignedInt(bytes[1]);
        int c = Byte.toUnsignedInt(bytes[2]);
        return a > 0 && a < 224 && a != 10 && a != 127
                && !(a == 100 && b >= 64 && b <= 127)
                && !(a == 169 && b == 254)
                && !(a == 172 && b >= 16 && b <= 31)
                && !(a == 192 && (b == 168 || (b == 0 && (c == 0 || c == 2)) || (b == 88 && c == 99)))
                && !(a == 198 && (b == 18 || b == 19 || (b == 51 && c == 100)))
                && !(a == 203 && b == 0 && c == 113);
    }

    private static ResponseStatusException invalid() {
        return new ResponseStatusException(HttpStatus.BAD_REQUEST,
                "Use a public HTTPS hostname on port 443 with no path, credentials, query, or fragment");
    }
}
