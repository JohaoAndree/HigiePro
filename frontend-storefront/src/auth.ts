import Keycloak from 'keycloak-js';

export const keycloak = new Keycloak({ url: `${window.location.origin}/auth`, realm: 'higiepro', clientId: 'higiepro-tienda' });

export const autenticado = () => !!keycloak.authenticated;

/** El usuario de la tienda es "cliente-{id}" (5.4 T-ECO-07). */
export function clienteId(): number | null {
  const u = (keycloak.tokenParsed as any)?.preferred_username as string | undefined;
  const m = u?.match(/^cliente-(\d+)$/);
  return m ? Number(m[1]) : null;
}

export function nombre() {
  const t = keycloak.tokenParsed as any;
  return t ? `${t.given_name ?? ''} ${t.family_name ?? ''}`.trim() || t.preferred_username : '';
}

export const ingresar = () => keycloak.login({ redirectUri: window.location.href });
export const salir = () => keycloak.logout({ redirectUri: `${window.location.origin}/tienda/` });
