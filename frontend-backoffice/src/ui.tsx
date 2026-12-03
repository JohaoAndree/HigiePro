import { ReactNode, useEffect, useState } from 'react';
import { ApiError } from './api';

export const moneda = (n: any) =>
  n === null || n === undefined || n === '' ? '—' : `S/ ${Number(n).toLocaleString('es-PE', { minimumFractionDigits: 2, maximumFractionDigits: 2 })}`;

export const fecha = (s: any, conSegundos = false) => {
  if (!s) return '—';
  const d = new Date(s);
  if (isNaN(d.getTime())) return String(s);
  return d.toLocaleString('es-PE', { day: '2-digit', month: '2-digit', year: 'numeric', hour: '2-digit', minute: '2-digit', ...(conSegundos ? { second: '2-digit' } : {}) });
};

const COLOR: Record<string, string> = {
  ACTIVO: 'verde', INACTIVO: 'gris', PENDIENTE: 'ambar', PENDIENTE_PAGO: 'ambar', PENDIENTE_VERIFICACION: 'naranja', CONFIRMADO: 'azul',
  EN_PREPARACION: 'violeta', DESPACHADO: 'violeta', ENTREGADO: 'verde', CANCELADO: 'rojo', REGISTRADO: 'ambar', EN_EVALUACION: 'azul',
  CON_RESPUESTA: 'violeta', CERRADO: 'verde', ENCOLADA: 'ambar', ENVIANDO: 'azul', PENDIENTE_REINTENTO: 'naranja', ENTREGADA: 'verde', FALLIDA: 'rojo',
  OK: 'verde', DEGRADADO: 'naranja', NO_DISPONIBLE: 'rojo', DESCONOCIDO: 'gris', DISPONIBLE: 'verde', POCAS_UNIDADES: 'naranja', AGOTADO: 'rojo',
  ALTA: 'rojo', MEDIA: 'ambar', BAJA: 'gris', B2B: 'azul', B2C: 'violeta', ECOMMERCE: 'violeta', TIENDA: 'gris',
};

export function Etiqueta({ valor, titulo }: { valor: any; titulo?: string }) {
  const v = String(valor ?? '—');
  return <span className={`chip chip-${COLOR[v] ?? 'gris'}`} title={titulo} data-testid={`estado-${v}`}>{v.replaceAll('_', ' ')}</span>;
}

export function Seccion({ titulo, acciones, children, id }: { titulo: ReactNode; acciones?: ReactNode; children: ReactNode; id?: string }) {
  return (
    <section className="tarjeta" id={id}>
      <div className="tarjeta-cab"><h3>{titulo}</h3>{acciones && <div className="acciones">{acciones}</div>}</div>
      {children}
    </section>
  );
}

export function Cargando({ texto = 'Cargando…' }: { texto?: string }) {
  return <div className="cargando" role="status">{texto}</div>;
}

export function ErrorApi({ error, alCerrar }: { error: any; alCerrar?: () => void }) {
  if (!error) return null;
  const e = error as ApiError;
  const det = e.detalle ?? {};
  return (
    <div className={`alerta ${e.status === 409 ? 'alerta-ambar' : 'alerta-roja'}`} role="alert" data-testid="error-api">
      <div><strong>{e.codigo ? `${e.codigo}: ` : ''}</strong>{e.message}</div>
      {det.campos && <ul>{Object.entries(det.campos).map(([k, v]) => <li key={k}><b>{k}</b>: {String(v)}</li>)}</ul>}
      {det.faltantes && (
        <ul>{det.faltantes.map((f: any) => <li key={f.sku}><b>{f.sku}</b> {f.descripcion ?? f.nombre ?? ''}: solicitado {f.solicitado}, disponible {f.disponible}</li>)}</ul>
      )}
      {det.modificadoPor && <div>Último cambio por <b>{det.modificadoPor}</b> el {fecha(det.modificadoEn, true)} (versión {det.versionActual}; usted leyó la {det.versionLeida}).</div>}
      {det.cambios && <ul>{det.cambios.map((c: any) => <li key={c.sku}>{c.nombre ?? c.sku}: aceptado {moneda(c.precioAceptado)} → vigente {moneda(c.precioVigente)}</li>)}</ul>}
      {e.instancia && <div className="tenue">Atendido por {e.instancia}</div>}
      {alCerrar && <button className="btn btn-sec btn-mini" onClick={alCerrar}>Cerrar</button>}
    </div>
  );
}

export function Exito({ children }: { children: ReactNode }) {
  return <div className="alerta alerta-verde" role="status" data-testid="exito">{children}</div>;
}

export function Paginador({ pagina, tamano, total, cambiar }: { pagina: number; tamano: number; total: number; cambiar: (p: number) => void }) {
  const paginas = Math.max(1, Math.ceil(total / tamano));
  return (
    <div className="paginador">
      <button className="btn btn-sec btn-mini" disabled={pagina <= 0} onClick={() => cambiar(pagina - 1)}>‹ Anterior</button>
      <span>Página {pagina + 1} de {paginas} · {total} registros</span>
      <button className="btn btn-sec btn-mini" disabled={pagina + 1 >= paginas} onClick={() => cambiar(pagina + 1)}>Siguiente ›</button>
    </div>
  );
}

export function Pestanas({ opciones, activa, cambiar }: { opciones: [string, string][]; activa: string; cambiar: (k: string) => void }) {
  return (
    <div className="pestanas" role="tablist">
      {opciones.map(([k, t]) => (
        <button key={k} role="tab" aria-selected={activa === k} className={activa === k ? 'activa' : ''} onClick={() => cambiar(k)} data-testid={`pestana-${k}`}>{t}</button>
      ))}
    </div>
  );
}

/** Carga datos con estado de carga/error y permite recargar. */
export function useCarga<T>(f: () => Promise<T>, deps: any[] = []) {
  const [datos, setDatos] = useState<T | null>(null);
  const [error, setError] = useState<any>(null);
  const [cargando, setCargando] = useState(true);
  const [n, setN] = useState(0);
  useEffect(() => {
    let vivo = true;
    setCargando(true);
    f().then((d) => { if (vivo) { setDatos(d); setError(null); } }).catch((e) => { if (vivo) setError(e); }).finally(() => { if (vivo) setCargando(false); });
    return () => { vivo = false; };
    // eslint-disable-next-line react-hooks/exhaustive-deps
  }, [...deps, n]);
  return { datos, error, cargando, recargar: () => setN((x) => x + 1), setDatos };
}

export function Tabla({ columnas, filas, vacio = 'Sin registros', clave }: { columnas: [string, (f: any) => ReactNode][]; filas: any[]; vacio?: string; clave?: (f: any, i: number) => any }) {
  return (
    <div className="tabla-contenedor">
      <table className="tabla">
        <thead><tr>{columnas.map(([t]) => <th key={t}>{t}</th>)}</tr></thead>
        <tbody>
          {filas.length === 0 && <tr><td colSpan={columnas.length} className="tenue">{vacio}</td></tr>}
          {filas.map((f, i) => <tr key={clave ? clave(f, i) : i}>{columnas.map(([t, c]) => <td key={t}>{c(f)}</td>)}</tr>)}
        </tbody>
      </table>
    </div>
  );
}

export function Kpi({ titulo, valor, nota, testid }: { titulo: string; valor: ReactNode; nota?: ReactNode; testid?: string }) {
  return (
    <div className="kpi" data-testid={testid}>
      <div className="kpi-titulo">{titulo}</div>
      <div className="kpi-valor">{valor}</div>
      {nota && <div className="kpi-nota">{nota}</div>}
    </div>
  );
}
