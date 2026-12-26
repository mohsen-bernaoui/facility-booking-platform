package io.github.mohsenbernaoui.booking.security;

import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationToken;

/** The signed-in person, as the token describes them. */
public record CurrentUser(String id, String name, boolean managesBookings) {

    public static CurrentUser of(JwtAuthenticationToken token) {
        String name = token.getToken().getClaimAsString("name");
        if (name == null || name.isBlank()) {
            name = token.getToken().getClaimAsString("preferred_username");
        }
        boolean manages = token.getAuthorities().stream()
                .anyMatch(a -> a.getAuthority().equals("ROLE_MANAGER") || a.getAuthority().equals("ROLE_ADMIN"));
        return new CurrentUser(token.getToken().getSubject(), name == null ? "Unknown" : name, manages);
    }
}
