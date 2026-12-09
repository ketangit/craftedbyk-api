package com.craftedbyk.api.ops;

import org.springframework.boot.context.properties.ConfigurationProperties;

/**
 * Laser-operator endpoints ({@code /api/ops/**}), protected by Cloudflare Access.
 *
 * @param accessTeamDomain the Zero Trust team domain, for example {@code
 *     craftedbyk.cloudflareaccess.com} (env {@code APP_OPS_ACCESS_TEAM_DOMAIN}). Not secret.
 * @param accessAud the Application Audience (AUD) tag of the Access application (env {@code
 *     APP_OPS_ACCESS_AUD}). Not secret. If either value is empty, all ops requests are denied.
 * @param allowUnauthenticated skip the Access check. Only the {@code local} profile can set it: the
 *     application does not start if it is set without that profile.
 * @param refBaseUrl the start of the link in the QR code; the ref ID follows it.
 */
@ConfigurationProperties("app.ops")
public record OpsProperties(
    String accessTeamDomain, String accessAud, boolean allowUnauthenticated, String refBaseUrl) {

  public OpsProperties {
    accessTeamDomain = accessTeamDomain == null ? "" : accessTeamDomain.trim();
    accessAud = accessAud == null ? "" : accessAud.trim();
    refBaseUrl =
        refBaseUrl == null || refBaseUrl.isBlank() ? "https://craftedbyk.com/ref?" : refBaseUrl;
  }
}
