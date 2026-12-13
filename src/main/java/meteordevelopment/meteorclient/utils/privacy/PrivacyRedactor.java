/*
 * This file is part of the Meteor Client distribution (https://github.com/MeteorDevelopment/meteor-client).
 * Copyright (c) Meteor Development.
 */

package meteordevelopment.meteorclient.utils.privacy;

import java.net.InetAddress;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

public final class PrivacyRedactor {
    private static final Pattern HOME = homePattern(System.getProperty("user.home", ""));
    private static final Pattern USER = usernamePattern(System.getProperty("user.name", ""));
    private static final Pattern IP = Pattern.compile(
        "(?i)(?<![\\w.])(?:[a-f0-9]{0,4}:[a-f0-9:.]{0,40}:[a-f0-9:.]{0,40}(?:%[\\w.-]{1,64})?|(?:[0-9]{1,3}\\.){3}[0-9]{1,3})(?!\\w|\\.[0-9])"
    );
    private static final Pattern EMAIL = Pattern.compile("(?i)\\b[A-Z0-9._%+-]{1,64}@[A-Z0-9.-]{1,253}\\.[A-Z]{2,63}\\b");

    private PrivacyRedactor() {}

    public static String redact(String text) {
        if (text == null || text.isEmpty()) return text;
        if (HOME != null) text = HOME.matcher(text).replaceAll("[home]");
        if (USER != null) text = USER.matcher(text).replaceAll("[username]");
        text = EMAIL.matcher(text).replaceAll("[email]");

        Matcher matcher = IP.matcher(text);
        return matcher.replaceAll(result -> {
            String candidate = result.group();
            int length = candidate.length();
            while (length > 0 && candidate.charAt(length - 1) == '.') length--;
            String address = candidate.substring(0, length);
            int scope = address.indexOf('%');
            if (scope >= 0) address = address.substring(0, scope);
            try {
                InetAddress.ofLiteral(address);
                return "[ip]" + candidate.substring(length);
            } catch (IllegalArgumentException ignored) {
                return Matcher.quoteReplacement(candidate);
            }
        });
    }

    private static Pattern homePattern(String home) {
        if (home.length() <= 2) return null;
        String normalized = home.replace('\\', '/');
        String expression = String.join("[/\\\\]+",
            java.util.Arrays.stream(normalized.split("/", -1)).map(Pattern::quote).toList());
        return Pattern.compile("(?<![\\p{Alnum}_])" + expression + "(?![\\p{Alnum}_.-])", flags());
    }

    private static Pattern usernamePattern(String name) {
        if (name.isBlank()) return null;
        return Pattern.compile("(?<![\\p{Alnum}_])" + Pattern.quote(name) + "(?![\\p{Alnum}_])", flags());
    }

    private static int flags() {
        return java.io.File.separatorChar == '\\' ? Pattern.CASE_INSENSITIVE | Pattern.UNICODE_CASE : 0;
    }
}
