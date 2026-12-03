import { keycloak } from './auth';

export class ApiError extends Error {
  constructor(public status: number, public codigo: string, mensaje: string, public detalle: any, public instancia?: string) {
    super(mensaje);
  }
}

type Oyente = (i: { instancia: string; status: number; ms: number; ruta: string }) => void;
const oyentes = new Set<Oyente>();
export const alResponder = (f: Oyente) => { oyentes.add(f); return () => { oyentes.delete(f); }; };

/** Cliente de la API: agrega el token, mide el tiempo y publica qué réplica respondió (X-Instancia). */
export async function api<T = any>(ruta: string, opciones: { metodo?: string; cuerpo?: unknown; cabeceras?: Record<string, string> } = {}): Promise<T> {
  try {
    await keycloak.updateToken(30);
  } catch {
    keycloak.login();
  }
  const t0 = performance.now();
  const r = await fetch(ruta, {
    method: opciones.metodo ?? 'GET',
    headers: { Authorization: `Bearer ${keycloak.token}`, Accept: 'application/json',
      ...(opciones.cuerpo !== undefined ? { 'Content-Type': 'application/json' } : {}), ...(opciones.cabeceras ?? {}) },
    body: opciones.cuerpo !== undefined ? JSON.stringify(opciones.cuerpo) : undefined,
  });
  const ms = performance.now() - t0;
  const instancia = r.headers.get('X-Instancia') ?? '';
  oyentes.forEach((f) => f({ instancia, status: r.status, ms, ruta }));
  const texto = await r.text();
  let datos: any = null;
  try { datos = texto ? JSON.parse(texto) : null; } catch { datos = texto; }
  if (!r.ok) {
    throw new ApiError(r.status, datos?.codigo ?? `HTTP_${r.status}`, datos?.mensaje ?? (r.status === 403 ? 'Su rol no permite esta operación.' : `Error HTTP ${r.status}`), datos?.detalle, instancia);
  }
  return datos as T;
}

export const qs = (p: Record<string, any>) => {
  const s = new URLSearchParams();
  Object.entries(p).forEach(([k, v]) => { if (v !== undefined && v !== null && v !== '') s.set(k, String(v)); });
  const t = s.toString();
  return t ? `?${t}` : '';
};
