import { useEffect, useState } from 'react';
import { api } from '../api';
import { ErrorApi, Etiqueta, Seccion, Tabla, fecha } from '../ui';

const ESCENARIOS: [string, string, string, string][] = [
  ['carrera', 'Dos canales compiten por 5 unidades', 'ESCC-09', 'Ejecutivo B2B y compradora web piden 4 u. a la vez (barrera común).'],
  ['carrera-linea-sin-stock', 'Carrera con línea adicional sin stock', 'ESCC-09', 'El pedido B2B lleva una línea agotada: se rechaza completo sin reservas parciales.'],
  ['idempotencia', 'Idempotencia de compras y callbacks', 'ESCC-10', 'Misma compra repetida y en paralelo, clave incompatible, doble clic y callbacks repetidos.'],
  ['edicion-concurrente', 'Edición concurrente de ficha, caso y pedido', 'ESCC-06', 'Dos usuarios guardan la misma versión: uno gana y el otro recibe conflicto.'],
  ['revalidacion-checkout', 'Revalidación de precio y stock en checkout', 'ESCC-07', 'Cambia precio y disponibilidad con productos en el carrito.'],
  ['resiliencia', 'Proveedor caído: alerta, reintentos y recuperación', 'ESCC-12', 'Interrumpe mensajería, facturación o inventario.'],
  ['notificaciones', 'Notificaciones sin duplicar e interrupción del worker', 'ESCC-13', 'Latencia evento→cola, reproceso del evento y parada del worker.'],
  ['alta-disponibilidad', 'Caída de una réplica bajo tráfico', 'ESCC-04', 'Requiere configuración HA (2 réplicas).'],
  ['inventario-legado', 'Contrato y límite del inventario legado', 'ESCC-11', '40 consultas simultáneas, 2 s y concurrencia recibida.'],
  ['seguridad', 'Matriz de roles y propietario', 'ESCC-05', 'Accesos permitidos y denegados contra la API real.'],
  ['trazabilidad', 'Trazabilidad de estados y solo adición', 'ESCC-14', 'Sigue el mismo identificador hasta la base de datos.'],
  ['atencion-y-crm', 'Atención validada contra Pedidos y CRM', 'ESCC-08 · 18', 'Incidencia con pedido ajeno, cierre sin respuesta y pedido/caso en la ficha.'],
  ['recorrido-funcional', 'Recorrido funcional de los 5 módulos', 'RF', 'Cada requisito contra la API real con la cuenta de su rol.'],
  ['modificabilidad', 'Criterio, motivo e indicador por configuración', 'ESCC-16', 'Sin redesplegar ni modificar código.'],
  ['sustitucion-proveedor', 'Sustitución de proveedor por configuración', 'ESCC-17', 'Mensajería A↔B e inventario LEGADO↔WMS.'],
  ['limite-solicitudes', 'Límite de solicitudes por IP', 'ESC-ECO-12', '60 solicitudes simultáneas a la entrada pública.'],
];

const PROVEEDORES: [string, string][] = [['inventario_legado', 'Inventario legado'], ['inventario_wms', 'WMS nuevo'], ['mensajeria_a', 'Mensajería A'], ['mensajeria_b', 'Mensajería B'], ['facturacion', 'Facturación'], ['pasarela', 'Pasarela ficticia']];

export default function Laboratorio() {
  const [estado, setEstado] = useState<any>(null);
  const [resultado, setResultado] = useState<any>(null);
  const [error, setError] = useState<any>(null);
  const [corriendo, setCorriendo] = useState<{ nombre: string; desde: number } | null>(null);
  const [ahora, setAhora] = useState(Date.now());
  const [param, setParam] = useState({ proveedor: 'mensajeria', factor: 60, modoHa: 'matar', rolling: false });
  const cargar = () => api('/lab/api/estado').then(setEstado).catch(setError);
  useEffect(() => { cargar(); const t = setInterval(cargar, 5000); return () => clearInterval(t); }, []);
  useEffect(() => { if (!corriendo) return; const t = setInterval(() => setAhora(Date.now()), 500); return () => clearInterval(t); }, [corriendo]);

  const ejecutar = async (nombre: string) => {
    setError(null);
    setResultado(null);
    setCorriendo({ nombre, desde: Date.now() });
    const cuerpo = nombre === 'resiliencia' ? { proveedor: param.proveedor, factor: Number(param.factor) }
      : nombre === 'alta-disponibilidad' ? { modo: param.modoHa, rolling: param.rolling } : {};
    try { setResultado(await api(`/lab/api/escenarios/${nombre}`, { metodo: 'POST', cuerpo })); } catch (e) { setError(e); } finally { setCorriendo(null); cargar(); }
  };
  const control = async (ruta: string, cuerpo?: any) => {
    setError(null);
    try { await api(ruta, { metodo: 'POST', cuerpo: cuerpo ?? {} }); cargar(); } catch (e) { setError(e); }
  };
  const verEvidencia = async (archivo: string) => setResultado(await api(`/lab/api/evidencias/archivo?ruta=${encodeURIComponent(archivo)}`));

  const sim = Object.fromEntries((estado?.simuladores?.proveedores ?? []).map((p: any) => [p.clave, p]));
  const prov = Object.fromEntries((estado?.integracion?.proveedores ?? []).map((p: any) => [p.servicio, p.adaptador_activo]));
  return (
    <>
      <div className="ficha-cab">
        <div><h1>Laboratorio técnico de la demo</h1>
          <p className="tenue">Controles técnicos SEPARADOS de los servicios de negocio: solo rol DEMO_TECNICO y entorno local. Cada escenario usa las rutas reales de la API y guarda evidencia en <span className="mono">codigo/evidencias/</span>.</p></div>
        <div className="acciones">
          <button className="btn btn-sec" onClick={() => control('/lab/api/nueva-ejecucion')} data-testid="nueva-ejecucion">Preparar ejecución nueva</button>
          <button className="btn btn-ambar" onClick={() => control('/lab/api/recuperar')} data-testid="recuperar-entorno">Recuperar entorno</button>
        </div>
      </div>
      <ErrorApi error={error} alCerrar={() => setError(null)} />
      {estado && (
        <div className="kpis">
          <div className="kpi"><div className="kpi-titulo">Configuración</div><div className="kpi-valor" data-testid="lab-configuracion">{estado.configuracion}</div>
            <div className="kpi-nota">{Object.entries(estado.replicas).map(([n, r]: any) => `${n}: ${r.instancia ? 'activa' : 'sin respuesta'}`).join(' · ')}</div></div>
          <div className="kpi"><div className="kpi-titulo">Worker</div><div className="kpi-valor">{estado.worker?.backlog?.total ?? '—'}</div>
            <div className="kpi-nota">eventos pendientes · último sondeo {fecha(estado.worker?.ultimoSondeo, true)}</div></div>
          <div className="kpi"><div className="kpi-titulo">Reloj de demo</div><div className="kpi-valor">×{estado.integracion?.relojFactor ?? 1}</div>
            <div className="acciones"><button className="btn btn-sec btn-mini" onClick={() => control('/lab/api/reloj', { factor: 1 })}>×1 real</button>
              <button className="btn btn-sec btn-mini" onClick={() => control('/lab/api/reloj', { factor: 60 })}>×60</button></div></div>
          <div className="kpi"><div className="kpi-titulo">Adaptadores activos</div><div style={{ fontWeight: 700 }}>{prov.MENSAJERIA ?? '—'} · {prov.INVENTARIO ?? '—'}</div>
            <div className="acciones" style={{ marginTop: 4 }}>
              <button className="btn btn-sec btn-mini" onClick={() => control('/lab/api/proveedores/adaptador', { servicio: 'MENSAJERIA', adaptador: prov.MENSAJERIA === 'MENSAJERIA_A' ? 'MENSAJERIA_B' : 'MENSAJERIA_A' })}>Mensajería A↔B</button>
              <button className="btn btn-sec btn-mini" onClick={() => control('/lab/api/proveedores/adaptador', { servicio: 'INVENTARIO', adaptador: prov.INVENTARIO === 'LEGADO' ? 'WMS' : 'LEGADO' })}>Inventario LEGADO↔WMS</button></div></div>
        </div>
      )}
      <div className="cuadricula-2">
        <Seccion titulo="Escenarios de calidad (mecanismos reales)">
          <div className="filtros" style={{ marginBottom: 8 }}>
            <label className="tenue">Resiliencia: <select value={param.proveedor} onChange={(e) => setParam({ ...param, proveedor: e.target.value })}><option value="mensajeria">mensajería</option><option value="facturacion">facturación</option><option value="inventario">inventario</option></select></label>
            <label className="tenue">reloj ×<input type="number" min={1} value={param.factor} onChange={(e) => setParam({ ...param, factor: Number(e.target.value) })} style={{ width: 60 }} /></label>
            <label className="tenue">HA: <select value={param.modoHa} onChange={(e) => setParam({ ...param, modoHa: e.target.value })}><option value="matar">caída abrupta (kill)</option><option value="detener">apagado ordenado</option><option value="falla-proceso">falla de proceso (Docker reinicia)</option></select></label>
            <label className="tenue"><input type="checkbox" checked={param.rolling} onChange={(e) => setParam({ ...param, rolling: e.target.checked })} /> despliegue escalonado</label>
          </div>
          <Tabla filas={ESCENARIOS} clave={(e) => e[0]} columnas={[['Escenario', (e) => <><b>{e[1]}</b><div className="tenue">{e[3]}</div></>], ['', (e) => <span className="chip chip-azul">{e[2]}</span>],
            ['', (e) => <button className="btn btn-mini" disabled={!!corriendo} onClick={() => ejecutar(e[0])} data-testid={`ejecutar-${e[0]}`}>Ejecutar</button>]]} />
        </Seccion>
        <div style={{ display: 'flex', flexDirection: 'column', gap: 16 }}>
          <Seccion titulo="Proveedores externos (SIMULADORES)">
            <Tabla filas={PROVEEDORES} clave={(p) => p[0]} columnas={[['Proveedor', (p) => p[1]], ['Modo', (p) => <Etiqueta valor={({ normal: 'OK', lento: 'DEGRADADO', caido: 'NO_DISPONIBLE' } as any)[sim[p[0]]?.modo] ?? 'DESCONOCIDO'} titulo={sim[p[0]]?.modo} />],
              ['', (p) => <div className="acciones">{['normal', 'lento', 'caido'].map((m) => <button key={m} className="btn btn-sec btn-mini" onClick={() => control('/lab/api/proveedores/modo', { proveedor: p[0], modo: m })} data-testid={`modo-${p[0]}-${m}`}>{m}</button>)}</div>]]} />
            <p className="tenue">Receptores locales: <a href="/simuladores/" target="_blank" rel="noreferrer">/simuladores/</a> (mensajes, comprobantes, pagos y concurrencia recibida).</p>
          </Seccion>
          <Seccion titulo="Réplicas y worker (Docker del proyecto «higiepro»)">
            <Tabla filas={Array.isArray(estado?.contenedores) ? estado.contenedores : []} clave={(c) => c.id} columnas={[['Servicio', (c) => c.servicio], ['Estado', (c) => <>{c.estado} <span className="tenue">{c.detalle}</span></>],
              ['', (c) => (['higiepro-backend-1', 'higiepro-backend-2', 'higiepro-worker'].includes(c.servicio) ? <div className="acciones">
                <button className="btn btn-sec btn-mini" onClick={() => control(`/lab/api/replicas/${c.servicio}/detener`)}>detener</button>
                <button className="btn btn-peligro btn-mini" onClick={() => control(`/lab/api/replicas/${c.servicio}/matar`)}>matar</button>
                <button className="btn btn-mini" onClick={() => control(`/lab/api/replicas/${c.servicio}/iniciar`)}>iniciar</button></div> : null)]]} />
          </Seccion>
        </div>
      </div>
      {corriendo && <div className="alerta alerta-azul" data-testid="escenario-corriendo">Ejecutando «{corriendo.nombre}»… {Math.round((ahora - corriendo.desde) / 1000)} s</div>}
      {resultado && <Resultado r={resultado} />}
      <Seccion titulo="Evidencias guardadas (codigo/evidencias)">
        <Tabla filas={estado?.evidencias ?? []} clave={(e) => e.archivo} columnas={[['Fecha', (e) => fecha(e.fecha, true)], ['Escenario', (e) => e.titulo ?? e.escenario], ['Config.', (e) => e.configuracion],
          ['Resultado', (e) => (e.cumple === true ? <span className="chip chip-verde">CUMPLE</span> : e.cumple === false ? <span className="chip chip-rojo">NO CUMPLE</span> : <span className="chip chip-gris">—</span>)],
          ['Resumen', (e) => <span className="tenue">{e.resumen}</span>], ['', (e) => <button className="btn btn-sec btn-mini" onClick={() => verEvidencia(e.archivo)}>Ver</button>]]} />
      </Seccion>
    </>
  );
}

function Resultado({ r }: { r: any }) {
  const esCarrera = String(r.escenario).startsWith('carrera');
  return (
    <Seccion titulo={<>{r.titulo} {r.conclusion?.cumple === true ? <span className="chip chip-verde" data-testid="resultado-cumple">CUMPLE</span> : r.conclusion?.cumple === false ? <span className="chip chip-rojo" data-testid="resultado-no-cumple">NO CUMPLE</span> : null}</>}
      acciones={<span className="tenue">Ejecución {r.ejecucion} · {r.configuracion} · {fecha(r.fecha, true)} {r.relojFactor > 1 ? `· reloj ×${r.relojFactor}` : ''} · {r.archivo}</span>}>
      {esCarrera && <Carrera r={r} />}
      {r.criterios && (
        <ul data-testid="criterios">{Object.entries(r.criterios).map(([k, v]) => <li key={k}>{v ? '✅' : '❌'} {k.replace(/([A-Z])/g, ' $1').toLowerCase()}</li>)}</ul>
      )}
      <div className="cuadricula-2">
        <div><b>Esperado</b><ul>{[].concat(r.esperado ?? []).map((x: string) => <li key={x}>{x}</li>)}</ul></div>
        <div><b>Observado</b><ul>{[].concat(r.observado ?? []).map((x: string) => <li key={x}>{x}</li>)}</ul></div>
      </div>
      {r.limitaciones && <div className="alerta alerta-azul"><b>Limitaciones:</b><ul>{[].concat(r.limitaciones).map((x: string) => <li key={x}>{x}</li>)}</ul></div>}
      {(r.verificaciones ?? []).map((v: any, i: number) => (
        <details key={i} open={esCarrera && i < 2}>
          <summary><b>{v.titulo}</b> <span className="tenue">({v.filas?.length ?? 0} filas)</span></summary>
          <p className="mono tenue">{v.sql}{v.parametros?.length ? `  -- parámetros: ${JSON.stringify(v.parametros)}` : ''}</p>
          <Tabla filas={v.filas ?? []} columnas={Object.keys(v.filas?.[0] ?? {}).map((k) => [k, (f: any) => <span className="mono">{typeof f[k] === 'object' ? JSON.stringify(f[k]) : String(f[k] ?? '—')}</span>] as [string, (f: any) => any])} />
        </details>
      ))}
      <details><summary>JSON completo de la evidencia</summary><pre className="json">{JSON.stringify(r, null, 2)}</pre></details>
    </Seccion>
  );
}

/** Microsegundos → "0,247 ms" (coma decimal, sin ambigüedad con separadores de miles). */
function msDesdeMicros(micros?: number | null) {
  if (micros == null) return 'n/d';
  return `${(micros / 1000).toFixed(3).replace('.', ',')} ms`;
}

function Carrera({ r }: { r: any }) {
  const sku = r.verificaciones?.[0]?.filas?.[0];
  const ganadorEnlace = r.enlaces?.pedidoGanador;
  return (
    <div data-testid="resultado-carrera">
      <div className="carrera">
        {r.solicitudes.map((s: any) => {
          const gano = s.status === 200;
          return (
            <div key={s.participante} className={`canal ${gano ? 'gano' : 'perdio'}`} data-testid={gano ? 'canal-ganador' : 'canal-rechazado'}>
              <div className="tenue">{s.participante}</div>
              <div className="grande">{gano ? '✅ CONFIRMADO' : '⛔ RECHAZADO'}</div>
              <div>HTTP {s.status} · {s.codigo ?? s.respuesta?.resultado} · {s.ms} ms · réplica <b>{s.instancia}</b></div>
              <div className="tenue">Salida tras la barrera +{msDesdeMicros(s.desfaseSalidaMicros)} · solicitud {s.solicitudId}</div>
              {gano ? <div>Pedido <b>{s.respuesta?.pedido?.codigo}</b> · reserva en BD {fecha(s.respuesta?.reservaEjecutadaEn, true)}</div>
                : <div>{s.respuesta?.mensaje}</div>}
            </div>
          );
        })}
      </div>
      {r.pago && <p className="tenue">Pago web ficticio {r.pago.referencia}: {r.pago.decision} → callback HTTP {r.pago.callback?.status} ({r.pago.callback?.respuesta?.estadoPedido}).</p>}
      <p className="tenue">Barrera común: {r.barrera?.participantes} solicitudes liberadas a la vez; salieron con {msDesdeMicros(r.barrera?.dispersionSalidaMicros)} de diferencia y llegaron al servidor con {msDesdeMicros(r.barrera?.dispersionRecepcionServidorMicros)} de diferencia.</p>
      {sku && (
        <>
          <b>Estado final en PostgreSQL de {sku.sku}</b>: físico {sku.fisico} · reservado {sku.reservado} · disponible {sku.disponible} · reservas activas {sku.suma_reservas_activas} · sin sobreventa: {String(sku.sin_sobreventa)}
          <div className="barra-stock" style={{ marginTop: 6 }} data-testid="barra-stock">
            <div style={{ flex: sku.reservado, background: '#6941c6' }}>{sku.reservado} reservadas</div>
            <div style={{ flex: Math.max(0, sku.disponible), background: '#17b26a' }}>{sku.disponible} disponible</div>
          </div>
        </>
      )}
      <div className="acciones" style={{ marginTop: 10 }}>
        {ganadorEnlace && <a className="btn btn-sec btn-mini" href={ganadorEnlace} target="_blank" rel="noreferrer">Abrir pedido ganador</a>}
        <a className="btn btn-sec btn-mini" href={r.enlaces?.pedidoB2b} target="_blank" rel="noreferrer">Abrir pedido B2B</a>
        <a className="btn btn-sec btn-mini" href={r.enlaces?.fichaCliente} target="_blank" rel="noreferrer">Abrir ficha del cliente ganador</a>
        <a className="btn btn-sec btn-mini" href="/simuladores/" target="_blank" rel="noreferrer">Receptor de notificaciones</a>
        <span className="tenue">(las vistas de negocio piden iniciar sesión con un rol de negocio, p. ej. ejecutivo.lima)</span>
      </div>
    </div>
  );
}
