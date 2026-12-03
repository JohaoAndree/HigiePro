// Evidencia por ejecución: JSON completo + resumen Markdown en codigo/evidencias/<fecha>_<configuración>/.
import { mkdirSync, writeFileSync, readdirSync, statSync, readFileSync, existsSync } from 'node:fs';
import { join } from 'node:path';

const RAIZ = process.env.LAB_EVIDENCIAS_DIR || '/evidencias';

function marca() {
  const d = new Date();
  const z = (n) => String(n).padStart(2, '0');
  const local = new Date(d.getTime() - 5 * 3600 * 1000); // hora de Lima (UTC-5) para nombres legibles
  return {
    dia: `${local.getUTCFullYear()}${z(local.getUTCMonth() + 1)}${z(local.getUTCDate())}`,
    hora: `${z(local.getUTCHours())}${z(local.getUTCMinutes())}${z(local.getUTCSeconds())}`,
  };
}

export function idEjecucion(prefijo = 'R') {
  const m = marca();
  return `${prefijo}${m.dia.slice(4)}-${m.hora}`;
}

/**
 * evidencia = { escenario, configuracion, objetivo, estadoInicial, acciones, esperado, observado, verificaciones, conclusion, ... }
 */
export function guardar(evidencia) {
  const m = marca();
  const carpeta = join(RAIZ, `${m.dia}_${(evidencia.configuracion || 'NORMAL').toUpperCase()}`);
  mkdirSync(carpeta, { recursive: true });
  const base = `${m.hora}_${evidencia.escenario}`;
  const registro = { ...evidencia, guardadaEn: new Date().toISOString(), archivo: `${carpeta.replace(RAIZ, 'evidencias')}/${base}.json` };
  writeFileSync(join(carpeta, `${base}.json`), JSON.stringify(registro, null, 2), 'utf8');
  writeFileSync(join(carpeta, `${base}.md`), markdown(registro), 'utf8');
  return registro.archivo;
}

function markdown(e) {
  const l = [];
  l.push(`# Evidencia: ${e.titulo || e.escenario}`);
  l.push('');
  l.push(`- **Ejecución:** \`${e.ejecucion || '-'}\` · **Configuración:** ${e.configuracion || 'NORMAL'} · **Fecha:** ${e.fecha || e.guardadaEn}`);
  if (e.relojFactor && e.relojFactor > 1) l.push(`- **RELOJ ACELERADO ×${e.relojFactor}** (los minutos del calendario se muestran en segundos equivalentes)`);
  if (e.escenariosCalidad) l.push(`- **Escenarios:** ${e.escenariosCalidad.join(', ')}`);
  l.push(`- **Resultado:** ${e.conclusion?.cumple === true ? '✅ CUMPLE' : e.conclusion?.cumple === false ? '❌ NO CUMPLE' : '⚠️ ' + (e.conclusion?.estado || 'parcial')}`);
  l.push('');
  if (e.objetivo) { l.push('## Objetivo'); l.push(e.objetivo); l.push(''); }
  if (e.esperado) { l.push('## Resultado esperado'); [].concat(e.esperado).forEach((x) => l.push(`- ${x}`)); l.push(''); }
  if (e.observado) { l.push('## Resultado observado'); [].concat(e.observado).forEach((x) => l.push(`- ${x}`)); l.push(''); }
  if (e.conclusion?.detalle) { l.push('## Conclusión'); l.push(e.conclusion.detalle); l.push(''); }
  if (e.limitaciones) { l.push('## Limitaciones'); [].concat(e.limitaciones).forEach((x) => l.push(`- ${x}`)); l.push(''); }
  l.push('## Datos completos');
  l.push(`Ver el JSON con el mismo nombre (estado inicial, solicitudes, respuestas, tiempos y consultas SQL de verificación).`);
  return l.join('\n');
}

export function listar(limite = 60) {
  if (!existsSync(RAIZ)) return [];
  const r = [];
  for (const carpeta of readdirSync(RAIZ)) {
    const ruta = join(RAIZ, carpeta);
    if (!statSync(ruta).isDirectory()) continue;
    for (const f of readdirSync(ruta)) {
      if (!f.endsWith('.json')) continue;
      try {
        const e = JSON.parse(readFileSync(join(ruta, f), 'utf8'));
        r.push({ archivo: `evidencias/${carpeta}/${f}`, escenario: e.escenario, titulo: e.titulo, configuracion: e.configuracion, ejecucion: e.ejecucion,
          fecha: e.fecha || e.guardadaEn, cumple: e.conclusion?.cumple ?? null, resumen: e.conclusion?.resumen || null });
      } catch { /* archivo ajeno */ }
    }
  }
  return r.sort((a, b) => String(b.fecha).localeCompare(String(a.fecha))).slice(0, limite);
}

export function leer(archivo) {
  const ruta = join(RAIZ, archivo.replace(/^evidencias\//, ''));
  if (!ruta.startsWith(RAIZ) || !existsSync(ruta)) return null;
  return JSON.parse(readFileSync(ruta, 'utf8'));
}
