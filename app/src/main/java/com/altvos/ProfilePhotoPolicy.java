package com.altvos;

// Parse the Google userinfo payload without Android APIs so the URL rules stay testable.
final class ProfilePhotoPolicy {
    static boolean acceptSelection(boolean ok, String type, String name) {
        return ok && "com.google".equals(type) && name != null && !name.isEmpty();
    }

    static String picture(String json) {
        if (json == null) return null;
        String key = "\"picture\"";
        int at = json.indexOf(key);
        if (at < 0) return null;
        int colon = json.indexOf(':', at + key.length());
        if (colon < 0) return null;
        int start = json.indexOf('"', colon + 1);
        if (start < 0) return null;
        StringBuilder url = new StringBuilder();
        for (int i = start + 1; i < json.length(); i++) {
            char c = json.charAt(i);
            if (c == '"') break;
            if (c == '\\' && i + 1 < json.length()) {
                url.append(json.charAt(++i));
                continue;
            }
            url.append(c);
        }
        String value = url.toString();
        if (value.startsWith("http://")) value = "https://" + value.substring(7);
        return value.startsWith("https://") ? sized(value) : null;
    }

    static String sized(String url) {
        if (url == null || url.isEmpty()) return url;
        if (url.contains("googleusercontent.com")) {
            int eq = url.lastIndexOf("=s");
            if (eq > 0) return url.substring(0, eq) + "=s192-c";
            return url + (url.contains("?") ? "&" : "") + (url.contains("?") ? "sz=192" : "=s192-c");
        }
        return url;
    }
}
