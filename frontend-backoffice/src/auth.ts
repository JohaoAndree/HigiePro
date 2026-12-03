import Keycloak from 'keycloak-js';

// OIDC Authorization Code + PKCE contra Keycloak (realm higiepro). Mismo origen: /auth.
export const keycloak = new Keycloak({ url: `${window.location.origin}/auth`, realm: 'higiepro', clientId: 'higiepro-backoffice' });

export function roles(): string[] {
  const r = (keycloak.tokenParsed as any)?.realm_access?.roles ?? [];
  return r.filter((x: string) => x === x.toUpperCase());
}

export const tiene = (...rs: string[]) => rs.some((r) => roles().includes(r));

export function usuario() {
  const t = keycloak.tokenParsed as any;
  return { usuario: t?.preferred_username ?? '', nombre: [t?.given_name, t?.family_name].filter(Boolean).join(' ') };
}

export const ETIQUETA_ROL: Record<string, string> = {
  COMERCIAL: 'Comercial', SUPERVISOR_VENTAS: 'Supervisor de ventas', ALMACEN: 'Almacén', FINANZAS: 'Finanzas', ATENCION: 'Atención',
  SUPERVISOR_POSTVENTA: 'Supervisor postventa', GERENCIA_COMERCIAL: 'Gerencia comercial', GERENCIA_GENERAL: 'Gerencia general',
  CLIENTE: 'Cliente', DEMO_TECNICO: 'Técnico de demo',
};
