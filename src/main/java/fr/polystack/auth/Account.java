package fr.polystack.auth;

/** A PolyStack account: username and role (admin or user). */
public record Account(String username, String role) {

    public static final String ROLE_ADMIN = "admin";
    public static final String ROLE_USER = "user";

    public boolean isAdmin() {
        return ROLE_ADMIN.equals(role);
    }
}
