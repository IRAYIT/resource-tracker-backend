package com.ikonicit.resource.tracker.security;

/**
 * The signed-in user. Rebuilt from the database on every request, so a role
 * change or a TERMINATED status takes effect immediately.
 * scope: FULL = normal login, PASSWORD = may only set a new password,
 *        VERIFY_EMAIL = may only verify the email address.
 */
public record AuthUser(Integer id, Integer permissionId, String email, String scope) {

    public boolean passwordChangeOnly() { return JwtService.SCOPE_PASSWORD.equals(scope); }
    public boolean emailVerifyOnly()    { return JwtService.SCOPE_VERIFY_EMAIL.equals(scope); }

    public boolean isAdmin()   { return permissionId != null && permissionId == 1; }
    public boolean isHr()      { return permissionId != null && permissionId == 2; }
    public boolean isManager() { return permissionId != null && permissionId == 3; }

    /** Admin, HR or Manager. */
    public boolean isStaff() { return isAdmin() || isHr() || isManager(); }
}