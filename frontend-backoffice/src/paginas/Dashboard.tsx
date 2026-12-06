import { useEffect, useState } from 'react';
import { Bar, BarChart, CartesianGrid, Cell, Legend, Line, LineChart, Pie, PieChart, ResponsiveContainer, Tooltip, XAxis, YAxis } from 'recharts';
import { api, qs } from '../api';
import { ErrorApi, Etiqueta, Exito, Kpi, Seccion, Tabla, fecha, moneda } from '../ui';

const COLORES = ['#0f766e', '#6941c6', '#dc6803', '#175cd3', '#b42318', '#067647', '#667085'];
const hoy = () => new Date().toLocaleDateString('en-CA', { timeZone: 'America/Lima' });
const haceDias = (n: number) => new Date(Date.now() - n * 864e5).toLocaleDateString('en-CA', { timeZone: 'America/Lima' });

export default function Dashboard() {
  const [periodo, setPeriodo] = useState({ desde: haceDias(29), hasta: hoy() });
  const [datos, setDatos] = useState<any>(null);
  const [error, setError] = useState<any>(null);
  const [tiempo, setTiempo] = useState<number | null>(null);
  const [auto, setAuto] = useState(true);
  const [detalle, setDetalle] = useState<any>(null);
  const [ok, setOk] = useState<string | null>(null);
  const [nuevo, setNuevo] = useState({ codigo: '', nombre: '', fuente: 'hechos_ventas', medida: 'PROMEDIO_MONTO', campo: 'canal', valor: 'ECOMMERCE', formato: 'moneda' });

  const cargar = async () => {
    const t0 = performance.now();
    try {
      const d = await api(`/api/dashboard/metricas${qs(periodo)}`);
      setDatos(d);
      setError(null);
      setTiempo(Math.round(performance.now() - t0));
    } catch (e) { setError(e); }
  };
  useEffect(() => { cargar(); /* eslint-disable-next-line */ }, [periodo]);
  useEffect(() => {
    if (!auto) return;
    const t = setInterval(cargar, 10000);
    return () => clearInterval(t);
    // eslint-disable-next-line react-hooks/exhaustive-deps
  }, [auto, periodo]);

  const verRegistros = async (codigo: string, grupo?: string) => setDetalle({ tipo: 'registros', ...(await api(`/api/dashboard/indicadores/${codigo}/registros${qs({ ...periodo, grupo })}`)) });
  const conciliar = async (codigo: string) => setDetalle({ tipo: 'conciliacion', ...(await api(`/api/dashboard/indicadores/${codigo}/conciliacion${qs(periodo)}`)) });
  const crearIndicador = async (e: any) => {
    e.preventDefault();
    try {
      const r = await api('/api/dashboard/indicadores', { metodo: 'POST', cuerpo: { codigo: nuevo.codigo, nombre: nuevo.nombre, fuente: nuevo.fuente, medida: nuevo.medida, formato: nuevo.formato, visual: 'kpi',
        filtros: nuevo.valor ? [{ campo: nuevo.campo, op: '=', valor: nuevo.valor }] : [] } });
      setOk(`Indicador ${r.codigo} agregado por configuración (valor actual ${r.valorActual}). ${r.nota}`);
      cargar();
    } catch (ex) { setError(ex); }
  };

  const ind = (datos?.indicadores ?? []) as any[];
  const kpis = ind.filter((i) => !i.agrupar_por);
  const series = ind.filter((i) => i.agrupar_por);
  const fmt = (i: any, v: any) => (i.formato === 'moneda' ? moneda(v) : Number(v ?? 0).toLocaleString('es-PE'));
  const fuentesAfectadas = (datos?.fuentes ?? []).filter((f: any) => f.estado !== 'OK');
  return (
    <>
      <div className="ficha-cab">
        <div><h1>Dashboard ejecutivo (P-08)</h1><p className="tenue">Indicadores calculados desde tablas de hechos alimentadas por eventos; cada número enlaza a sus registros de origen.</p></div>
        <div className="filtros" data-testid="filtro-periodo">
          <button className="btn btn-sec btn-mini" onClick={() => setPeriodo({ desde: haceDias(6), hasta: hoy() })} data-testid="periodo-7">7 días</button>
          <button className="btn btn-sec btn-mini" onClick={() => setPeriodo({ desde: haceDias(29), hasta: hoy() })} data-testid="periodo-30">30 días</button>
          <button className="btn btn-sec btn-mini" onClick={() => setPeriodo({ desde: hoy().slice(0, 8) + '01', hasta: hoy() })} data-testid="periodo-mes">Mes actual</button>
          <input type="date" value={periodo.desde} onChange={(e) => setPeriodo({ ...periodo, desde: e.target.value })} aria-label="Desde" data-testid="periodo-desde" />
          <input type="date" value={periodo.hasta} onChange={(e) => setPeriodo({ ...periodo, hasta: e.target.value })} aria-label="Hasta" />
          <label className="tenue"><input type="checkbox" checked={auto} onChange={(e) => setAuto(e.target.checked)} /> auto 10 s</label>
        </div>
      </div>
      {fuentesAfectadas.length > 0 && (
        <div className="alerta alerta-roja" data-testid="alerta-fuentes"><b>Fuentes con problemas (ESC-ND-10):</b>
          <ul>{fuentesAfectadas.map((f: any) => <li key={f.fuente}><b>{f.fuente}</b> <Etiqueta valor={f.estado} /> {f.detalle} {f.detectado_en && <span className="tenue">(detectado {fecha(f.detectado_en, true)})</span>}</li>)}</ul>
          <span className="tenue">Los demás indicadores siguen disponibles con los datos ya registrados.</span></div>
      )}
      {ok && <Exito>{ok}</Exito>}
      <ErrorApi error={error} alCerrar={() => setError(null)} />
      {datos && (
        <>
          <div className="kpis">
            {kpis.map((i) => (
              <div key={i.codigo} className="kpi" data-testid={`kpi-${i.codigo}`}>
                <div className="kpi-titulo">{i.nombre}</div>
                <div className="kpi-valor">{i.error ? '—' : fmt(i, i.valor)}</div>
                <div className="kpi-nota">{i.error ?? i.descripcion}</div>
                <div className="acciones" style={{ marginTop: 6 }}>
                  <button className="btn btn-sec btn-mini" onClick={() => verRegistros(i.codigo)} data-testid={`registros-${i.codigo}`}>Registros</button>
                  {['hechos_ventas', 'hechos_pedidos', 'hechos_casos'].includes(i.fuente) && <button className="btn btn-sec btn-mini" onClick={() => conciliar(i.codigo)} data-testid={`conciliar-${i.codigo}`}>Conciliar</button>}
                  {!i.es_base && <span className="chip chip-violeta">nuevo · {i.creado_por}</span>}
                </div>
              </div>
            ))}
          </div>
          <div className="cuadricula">
            {series.map((i) => (
              <Seccion key={i.codigo} titulo={i.nombre} acciones={<>
                <button className="btn btn-sec btn-mini" onClick={() => verRegistros(i.codigo)}>Registros</button>
                {['hechos_ventas', 'hechos_pedidos', 'hechos_casos'].includes(i.fuente) && <button className="btn btn-sec btn-mini" onClick={() => conciliar(i.codigo)}>Conciliar</button>}</>}>
                <div style={{ height: 230 }} data-testid={`grafico-${i.codigo}`}>
                  <ResponsiveContainer>
                    {i.visual === 'linea' ? (
                      <LineChart data={(i.serie ?? []).map((x: any) => ({ ...x, valor: Number(x.valor) }))}><CartesianGrid strokeDasharray="3 3" /><XAxis dataKey="grupo" fontSize={11} /><YAxis fontSize={11} />
                        <Tooltip formatter={(v: any) => fmt(i, v)} /><Line type="monotone" dataKey="valor" stroke="#0f766e" strokeWidth={2} /></LineChart>
                    ) : i.visual === 'torta' ? (
                      <PieChart><Pie data={(i.serie ?? []).map((x: any) => ({ ...x, valor: Number(x.valor) }))} dataKey="valor" nameKey="grupo" outerRadius={80} label={(e: any) => e.grupo}
                        onClick={(e: any) => verRegistros(i.codigo, e.grupo)}>{(i.serie ?? []).map((_: any, k: number) => <Cell key={k} fill={COLORES[k % COLORES.length]} />)}</Pie>
                        <Tooltip formatter={(v: any) => fmt(i, v)} /><Legend /></PieChart>
                    ) : (
                      <BarChart data={(i.serie ?? []).map((x: any) => ({ ...x, valor: Number(x.valor) }))}><CartesianGrid strokeDasharray="3 3" /><XAxis dataKey="grupo" fontSize={11} /><YAxis fontSize={11} />
                        <Tooltip formatter={(v: any) => fmt(i, v)} /><Bar dataKey="valor" fill="#0f766e" onClick={(e: any) => verRegistros(i.codigo, e.grupo)} /></BarChart>
                    )}
                  </ResponsiveContainer>
                </div>
                <div className="tenue">{(i.serie ?? []).map((x: any) => `${x.grupo}: ${fmt(i, x.valor)}`).join(' · ')}</div>
              </Seccion>
            ))}
          </div>
          {detalle && (
            <Seccion titulo={detalle.tipo === 'registros' ? `Registros de origen de ${detalle.indicador} (${detalle.cantidad})` : `Conciliación de ${detalle.indicador} con ${detalle.moduloFuente}`}
              acciones={<button className="btn btn-sec btn-mini" onClick={() => setDetalle(null)}>Cerrar</button>}>
              {detalle.tipo === 'registros' ? (
                <>
                  <p className="mono tenue">{detalle.consultaSql}</p>
                  <Tabla filas={detalle.registros} columnas={Object.keys(detalle.registros[0] ?? {}).slice(0, 9).map((k) => [k, (r: any) => <span className={k.includes('id') ? 'mono' : ''}>{String(r[k] ?? '—').slice(0, 36)}</span>] as [string, (r: any) => any])} />
                </>
              ) : (
                <div data-testid="resultado-conciliacion">
                  <p>{detalle.coincide === true ? <span className="chip chip-verde">COINCIDE</span> : detalle.coincide === false ? <span className="chip chip-rojo">DIFERENCIAS</span> : <span className="chip chip-gris">N/D</span>}</p>
                  <pre className="json">{JSON.stringify(detalle, null, 2)}</pre>
                </div>
              )}
            </Seccion>
          )}
          <div className="cuadricula-2">
            <Seccion titulo="Estado de las fuentes y proveedores">
              <Tabla filas={datos.fuentes} clave={(f) => f.fuente} columnas={[['Fuente', (f) => <><b>{f.fuente}</b><div className="tenue">{f.descripcion}</div></>], ['Estado', (f) => <Etiqueta valor={f.estado} />],
                ['Detalle', (f) => f.detalle ?? '—'], ['Último OK', (f) => fecha(f.ultimo_ok_en, true)]]} />
            </Seccion>
            <Seccion titulo="Agregar indicador por configuración (ESC-ND-09)">
              <form className="formulario" onSubmit={crearIndicador}>
                <div className="campo"><label className="requerido">Código</label><input value={nuevo.codigo} onChange={(e) => setNuevo({ ...nuevo, codigo: e.target.value.toUpperCase() })} required data-testid="indicador-codigo" /></div>
                <div className="campo"><label className="requerido">Nombre</label><input value={nuevo.nombre} onChange={(e) => setNuevo({ ...nuevo, nombre: e.target.value })} required data-testid="indicador-nombre" /></div>
                <div className="campo"><label>Fuente</label><select value={nuevo.fuente} onChange={(e) => setNuevo({ ...nuevo, fuente: e.target.value })}>
                  <option value="hechos_ventas">Ventas</option><option value="hechos_pedidos">Pedidos</option><option value="hechos_casos">Casos</option><option value="hecho_cliente">Clientes</option></select></div>
                <div className="campo"><label>Medida</label><select value={nuevo.medida} onChange={(e) => setNuevo({ ...nuevo, medida: e.target.value })}>
                  {['CONTAR', 'SUMAR_MONTO', 'SUMAR_UNIDADES', 'PROMEDIO_MONTO', 'CONTAR_CLIENTES'].map((m) => <option key={m}>{m}</option>)}</select></div>
                <div className="campo"><label>Filtro (campo = valor)</label><div className="filtros"><input value={nuevo.campo} onChange={(e) => setNuevo({ ...nuevo, campo: e.target.value })} style={{ width: 110 }} />
                  <input value={nuevo.valor} onChange={(e) => setNuevo({ ...nuevo, valor: e.target.value.toUpperCase() })} style={{ width: 120 }} /></div></div>
                <div className="campo"><label>Formato</label><select value={nuevo.formato} onChange={(e) => setNuevo({ ...nuevo, formato: e.target.value })}><option value="moneda">Moneda</option><option value="numero">Número</option></select></div>
                <div><button className="btn" type="submit" data-testid="crear-indicador">Agregar indicador</button></div>
              </form>
            </Seccion>
          </div>
          <p className="tenue" data-testid="dashboard-tiempos">Generado {fecha(datos.generadoEn, true)} por {datos.instancia} · cálculo en servidor {datos.duracionMs} ms · tiempo hasta mostrar en el navegador {tiempo ?? '—'} ms
            {datos.relojFactor > 1 && ` · reloj ×${datos.relojFactor}`}</p>
        </>
      )}
    </>
  );
}
