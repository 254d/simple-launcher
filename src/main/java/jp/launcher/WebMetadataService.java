package jp.launcher;

import java.io.IOException;
import java.io.InputStream;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.Charset;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

final class WebMetadataService {
    private static final int MAX_FAVICON_RESPONSE_BYTES = 1_048_576;
    private static final HttpClient HTTP_CLIENT = HttpClient.newBuilder()
            .connectTimeout(java.time.Duration.ofSeconds(5))
            .followRedirects(HttpClient.Redirect.NORMAL)
            .build();
    private static final Pattern LINK_TAG_PATTERN = Pattern.compile("(?is)<link\\b[^>]*>");
    private static final Pattern HTML_ATTRIBUTE_PATTERN = Pattern.compile(
            "(?is)([a-z_:][a-z0-9_:.-]*)\\s*=\\s*(?:\"([^\"]*)\"|'([^']*)'|([^\\s>]+))");
    private static final Pattern TITLE_PATTERN = Pattern.compile("(?is)<title\\b[^>]*>(.*?)</title\\s*>");
    private static final Pattern HTML_ENTITY_PATTERN = Pattern.compile(
            "&(#(?:x[0-9a-f]{1,6}|[0-9]{1,7})|amp|lt|gt|quot|apos|nbsp);", Pattern.CASE_INSENSITIVE);
    private static final Pattern CHARSET_PATTERN = Pattern.compile(
            "(?i)charset\\s*=\\s*[\"']?([^\\s;\"']+)");

    private WebMetadataService() {
    }

    static String retrievePageTitle(String url) throws InterruptedException {
        URI pageUri = URI.create(url);
        if (!isHttpUri(pageUri))
            return null;
        HttpResource page = getResource(pageUri);
        if (page == null || !page.contentType().toLowerCase(Locale.ROOT).contains("html"))
            return null;

        Charset charset = StandardCharsets.UTF_8;
        Matcher charsetMatcher = CHARSET_PATTERN.matcher(page.contentType());
        if (charsetMatcher.find()) {
            try {
                charset = Charset.forName(charsetMatcher.group(1));
            } catch (IllegalArgumentException e) {
                // Use UTF-8 for missing or unsupported page encodings.
            }
        }

        Matcher titleMatcher = TITLE_PATTERN.matcher(new String(page.content(), charset));
        if (!titleMatcher.find())
            return null;
        return decodeHtmlEntities(titleMatcher.group(1)).replaceAll("\\s+", " ").trim();
    }

    static byte[] retrieveFavicon(String url) throws InterruptedException {
        URI pageUri = URI.create(url);
        if (!isHttpUri(pageUri))
            return null;

        HttpResource page = getResource(pageUri);
        URI resolvedPageUri = page == null ? pageUri : page.uri();
        if (page != null && page.contentType().toLowerCase(Locale.ROOT).contains("html")) {
            String html = new String(page.content(), StandardCharsets.UTF_8);
            for (URI iconUri : webpageIconUris(resolvedPageUri, html)) {
                byte[] icon = imageContent(getResource(iconUri));
                if (icon != null)
                    return icon;
            }
        }

        URI siteFavicon = resolvedPageUri.resolve("/favicon.ico");
        byte[] icon = imageContent(getResource(siteFavicon));
        if (icon != null)
            return icon;

        String host = resolvedPageUri.getHost();
        if (host == null)
            return null;
        String encodedHost = java.net.URLEncoder.encode(host, StandardCharsets.UTF_8);
        URI fallbackUri = URI.create("https://www.google.com/s2/favicons?sz=32&domain=" + encodedHost);
        return imageContent(getResource(fallbackUri));
    }

    private static HttpResource getResource(URI uri) throws InterruptedException {
        if (!isHttpUri(uri))
            return null;
        HttpRequest request = HttpRequest.newBuilder(uri)
                .timeout(java.time.Duration.ofSeconds(8))
                .header("User-Agent", "Mozilla/5.0")
                .GET()
                .build();
        try {
            HttpResponse<InputStream> response = HTTP_CLIENT.send(
                    request, HttpResponse.BodyHandlers.ofInputStream());
            try (InputStream body = response.body()) {
                if (response.statusCode() < 200 || response.statusCode() >= 300)
                    return null;
                byte[] content = body.readNBytes(MAX_FAVICON_RESPONSE_BYTES + 1);
                if (content.length > MAX_FAVICON_RESPONSE_BYTES)
                    return null;
                String contentType = response.headers().firstValue("Content-Type").orElse("");
                return new HttpResource(response.uri(), contentType, content);
            }
        } catch (IOException e) {
            return null;
        }
    }

    private static List<URI> webpageIconUris(URI pageUri, String html) {
        Set<URI> iconUris = new LinkedHashSet<>();
        Matcher tags = LINK_TAG_PATTERN.matcher(html);
        while (tags.find()) {
            String rel = null;
            String href = null;
            Matcher attributes = HTML_ATTRIBUTE_PATTERN.matcher(tags.group());
            while (attributes.find()) {
                String value = attributes.group(2) != null ? attributes.group(2)
                        : attributes.group(3) != null ? attributes.group(3)
                                : attributes.group(4);
                if ("rel".equalsIgnoreCase(attributes.group(1)))
                    rel = value;
                else if ("href".equalsIgnoreCase(attributes.group(1)))
                    href = value;
            }
            if (rel == null || href == null || !hasIconRelation(rel))
                continue;
            try {
                URI iconUri = pageUri.resolve(href.replace("&amp;", "&").trim());
                if (isHttpUri(iconUri))
                    iconUris.add(iconUri);
            } catch (IllegalArgumentException e) {
                // Ignore malformed page icon URLs and try the remaining candidates.
            }
        }
        return new ArrayList<>(iconUris);
    }

    private static boolean hasIconRelation(String rel) {
        for (String token : rel.toLowerCase(Locale.ROOT).split("\\s+"))
            if ("icon".equals(token) || token.endsWith("-icon"))
                return true;
        return false;
    }

    static boolean isHttpUri(URI uri) {
        String scheme = uri.getScheme();
        return uri.getHost() != null
                && ("http".equalsIgnoreCase(scheme) || "https".equalsIgnoreCase(scheme));
    }

    private static byte[] imageContent(HttpResource resource) {
        if (resource == null)
            return null;
        String contentType = resource.contentType().toLowerCase(Locale.ROOT);
        if (contentType.startsWith("text/") || contentType.contains("html") || contentType.contains("svg"))
            return null;
        return resource.content();
    }

    private static String decodeHtmlEntities(String text) {
        Matcher entities = HTML_ENTITY_PATTERN.matcher(text);
        StringBuilder decoded = new StringBuilder(text.length());
        int previousEnd = 0;
        while (entities.find()) {
            decoded.append(text, previousEnd, entities.start());
            String entity = entities.group(1);
            String replacement = switch (entity.toLowerCase(Locale.ROOT)) {
                case "amp" -> "&";
                case "lt" -> "<";
                case "gt" -> ">";
                case "quot" -> "\"";
                case "apos" -> "'";
                case "nbsp" -> "\u00a0";
                default -> decodeNumericHtmlEntity(entity, entities.group());
            };
            decoded.append(replacement);
            previousEnd = entities.end();
        }
        decoded.append(text, previousEnd, text.length());
        return decoded.toString();
    }

    private static String decodeNumericHtmlEntity(String entity, String original) {
        try {
            int codePoint = entity.toLowerCase(Locale.ROOT).startsWith("#x")
                    ? Integer.parseInt(entity.substring(2), 16)
                    : Integer.parseInt(entity.substring(1));
            if (Character.isValidCodePoint(codePoint)
                    && (codePoint < Character.MIN_SURROGATE || codePoint > Character.MAX_SURROGATE))
                return new String(Character.toChars(codePoint));
        } catch (NumberFormatException e) {
            // Preserve malformed entities as they appeared in the page.
        }
        return original;
    }

    private record HttpResource(URI uri, String contentType, byte[] content) {
    }
}
