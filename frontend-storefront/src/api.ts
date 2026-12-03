import { keycloak } from './auth';

export class ApiError extends Error {
  constructor(public status: number, public codigo: string, mensaje: string, public detalle: any) {
    super(mensaje);
  }
}

/** API orientada a la tienda (BFF /api/tienda/**). Envía el token solo si hay sesión. */
export async function api<T = any>(ruta: string, opciones: { metodo?: string; cuerpo?: unknown; cabeceras?: Record<string, string> } = {}): Promise<T> {
  if (keycloak.authenticated) {
    try { await keycloak.updateToken(30); } catch { /* sesión vencida: se intentará sin token */ }
  }
  const r = await fetch(ruta, {
    method: opciones.metodo ?? 'GET',
    headers: { Accept: 'application/json', ...(keycloak.authenticated && keycloak.token ? { Authorization: `Bearer ${keycloak.token}` } : {}),
      ...(opciones.cuerpo !== undefined ? { 'Content-Type': 'application/json' } : {}), ...(opciones.cabeceras ?? {}) },
    body: opciones.cuerpo !== undefined ? JSON.stringify(opciones.cuerpo) : undefined,
  });
  const texto = await r.text();
  let datos: any = null;
  try { datos = texto ? JSON.parse(texto) : null; } catch { datos = texto; }
  if (!r.ok) throw new ApiError(r.status, datos?.codigo ?? `HTTP_${r.status}`, datos?.mensaje ?? (r.status === 429 ? 'Demasiadas solicitudes; espere un momento.' : `Error ${r.status}`), datos?.detalle);
  return datos as T;
}

export const moneda = (n: any) => `S/ ${Number(n ?? 0).toLocaleString('es-PE', { minimumFractionDigits: 2, maximumFractionDigits: 2 })}`;
export const fecha = (s: any) => (s ? new Date(s).toLocaleString('es-PE', { dateStyle: 'short', timeStyle: 'short' }) : '—');
