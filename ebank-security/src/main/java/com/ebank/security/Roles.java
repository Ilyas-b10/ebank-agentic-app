package com.ebank.security;

/** Roles de realm Keycloak (realm ebank). Spring les voit sous la forme ROLE_<nom>. */
public final class Roles {

    public static final String CLIENT = "CLIENT";
    public static final String CONSEILLER = "CONSEILLER";
    /** Role technique des comptes de service (client credentials). Jamais attribue a une personne. */
    public static final String SERVICE = "SERVICE";

    private Roles() {
    }
}
