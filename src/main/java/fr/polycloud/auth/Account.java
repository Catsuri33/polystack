package fr.polycloud.auth;

/** Un compte PolyCloud : identifiant et rôle (admin ou user). */
public record Account(String username, String role) {

    public static final String ROLE_ADMIN = "admin";
    public static final String ROLE_USER = "user";

    public boolean isAdmin() {
        return ROLE_ADMIN.equals(role);
    }
}
