package io.github.mohsenbernaoui.booking.security;

import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationToken;

/** The signed-in person, as the token describes them. */
public record CurrentUser(String id, String username, String name, boolean managesBookings) {

    /** What the database columns holding a name accept. */
    private static final int LONGEST_NAME = 120;

    public static CurrentUser of(JwtAuthenticationToken token) {
        String id = token.getToken().getSubject();
        if (id == null) {
            throw new AccessDeniedException("The sign-in does not say who you are.");
        }
        // The display name is the person's own choice; the username is the account's, and they cannot change it.
        String username = token.getToken().getClaimAsString("preferred_username");
        String name = token.getToken().getClaimAsString("name");
        if (name == null || name.isBlank()) {
            name = username;
        }
        boolean manages = token.getAuthorities().stream()
                .anyMatch(a -> a.getAuthority().equals("ROLE_MANAGER") || a.getAuthority().equals("ROLE_ADMIN"));
        return new CurrentUser(id, username == null ? id : username, shorten(name == null ? "Unknown" : name), manages);
    }

    private static String shorten(String name) {
        return name.codePointCount(0, name.length()) <= LONGEST_NAME ? name
                : name.substring(0, name.offsetByCodePoints(0, LONGEST_NAME));
    }
}
