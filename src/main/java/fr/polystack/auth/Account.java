package fr.polystack.auth;

/** Un compte PolyStack : identifiant et rôle (admin ou user). */
public record Account(String username, String role) {

    public static final String ROLE_ADMIN = "admin";
    public static final String ROLE_USER = "user";

    public boolean isAdmin() {
        return ROLE_ADMIN.equals(role);
    }
}
