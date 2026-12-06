import { ReactNode, useEffect, useState } from 'react';
import { NavLink, Navigate, Route, Routes } from 'react-router-dom';
import { ETIQUETA_ROL, keycloak, roles, tiene, usuario } from './auth';
import { alResponder } from './api';
import { R } from './permisos';
import Inicio from './paginas/Inicio';
import ListaClientes from './paginas/clientes/ListaClientes';
import NuevoCliente from './paginas/clientes/NuevoCliente';
import FichaCliente from './paginas/clientes/FichaCliente';
import Segmentacion from './paginas/Segmentacion';
import ListaPedidos from './paginas/pedidos/ListaPedidos';
import NuevoPedido from './paginas/pedidos/NuevoPedido';
import DetallePedido from './paginas/pedidos/DetallePedido';
import Productos from './paginas/Productos';
import Bandeja from './paginas/atencion/Bandeja';
import NuevoCaso from './paginas/atencion/NuevoCaso';
import DetalleCaso from './paginas/atencion/DetalleCaso';
import ConfigAtencion from './paginas/atencion/ConfigAtencion';
import Notificaciones from './paginas/Notificaciones';
import Dashboard from './paginas/Dashboard';
import Laboratorio from './paginas/Laboratorio';


const DEMO_HABILITADA = import.meta.env.VITE_DEMO_HABILITADA === 'true';

function Protegida({ roles: rs, children }: { roles: string[]; children: ReactNode }) {
  if (!tiene(...rs)) {
    return <div className="alerta alerta-ambar" data-testid="sin-permiso">Su rol no tiene acceso a esta vista. Roles requeridos: {rs.map((r) => ETIQUETA_ROL[r] ?? r).join(', ')}.</div>;
  }
  return <>{children}</>;
}

export default function App() {
  const u = usuario();
  const [ultima, setUltima] = useState<{ instancia: string; ms: number; ruta: string } | null>(null);
  const [info, setInfo] = useState<any>(null);
  useEffect(() => alResponder((r) => { if (r.instancia) setUltima(r); }), []);
  useEffect(() => {
    const cargar = () => fetch('/api/info').then((r) => r.json()).then(setInfo).catch(() => setInfo(null));
    cargar();
    const t = setInterval(cargar, 15000);
    return () => clearInterval(t);
  }, []);
  const enlace = (a: string, texto: string, rs: string[], icono: string) =>
    tiene(...rs) ? <NavLink to={a} className={({ isActive }) => (isActive ? 'activa' : '')} data-testid={`nav-${a.slice(1) || 'inicio'}`}>{icono} {texto}</NavLink> : null;
  return (
    <div className="app">
      <nav className="lateral" aria-label="Navegación principal">
        <div className="marca">HigiePro<small>Back-office · datos ficticios</small></div>
        <NavLink to="/" end className={({ isActive }) => (isActive ? 'activa' : '')}>🏠 Inicio</NavLink>
        <div className="grupo">Comercial</div>
        {enlace('/clientes', 'Clientes (CRM)', R.crm, '👥')}
        {enlace('/segmentacion', 'Segmentación', R.segmentacion, '🎯')}
        {enlace('/pedidos', 'Pedidos', R.pedidos, '📦')}
        {enlace('/productos', 'Productos y stock', R.pedidos, '🧴')}
        <div className="grupo">Servicio</div>
        {enlace('/atencion', 'Atención al cliente', R.atencion, '🎧')}
        {enlace('/notificaciones', 'Notificaciones', R.notificaciones, '🔔')}
        <div className="grupo">Gestión</div>
        {enlace('/dashboard', 'Dashboard', R.dashboard, '📊')}
        {DEMO_HABILITADA && enlace('/laboratorio', 'Laboratorio (demo)', R.lab, '🧪')}
        <div className="grupo">Canales</div>
        <a href="/tienda/" target="_blank" rel="noreferrer">🛒 Abrir tienda web</a>
      </nav>
      <div className="principal">
        {info?.relojFactor > 1 && (
          <div className="reloj-acelerado" data-testid="reloj-acelerado">⏱ RELOJ DE DEMO ACELERADO ×{info.relojFactor}: los reintentos y vencimientos usan minutos escalados (1 min = {Math.round(60 / info.relojFactor)} s).</div>
        )}
        <header className="barra">
          <div className="tenue">Plataforma integrada HigiePro Comercial S.A.C. · Lima y Arequipa</div>
          <div className="usuario">
            <strong data-testid="usuario-actual">{u.nombre || u.usuario}</strong>
            <span className="tenue">({u.usuario})</span>
            {roles().map((r) => <span key={r} className="chip chip-azul">{ETIQUETA_ROL[r] ?? r}</span>)}
            <button className="btn btn-sec btn-mini" onClick={() => keycloak.logout({ redirectUri: window.location.origin + '/' })} data-testid="salir">Salir</button>
          </div>
        </header>
        <main className="contenido">
          <Routes>
            <Route path="/" element={DEMO_HABILITADA && tiene('DEMO_TECNICO') && roles().length === 1 ? <Navigate to="/laboratorio" /> : <Inicio />} />
            <Route path="/clientes" element={<Protegida roles={R.crm}><ListaClientes /></Protegida>} />
            <Route path="/clientes/nuevo" element={<Protegida roles={['COMERCIAL', 'SUPERVISOR_VENTAS']}><NuevoCliente /></Protegida>} />
            <Route path="/clientes/:id" element={<Protegida roles={R.crm}><FichaCliente /></Protegida>} />
            <Route path="/segmentacion" element={<Protegida roles={R.segmentacion}><Segmentacion /></Protegida>} />
            <Route path="/pedidos" element={<Protegida roles={R.pedidos}><ListaPedidos /></Protegida>} />
            <Route path="/pedidos/nuevo" element={<Protegida roles={['COMERCIAL', 'SUPERVISOR_VENTAS']}><NuevoPedido /></Protegida>} />
            <Route path="/pedidos/:id" element={<Protegida roles={R.pedidos}><DetallePedido /></Protegida>} />
            <Route path="/productos" element={<Protegida roles={R.pedidos}><Productos /></Protegida>} />
            <Route path="/atencion" element={<Protegida roles={R.atencion}><Bandeja /></Protegida>} />
            <Route path="/atencion/nuevo" element={<Protegida roles={['ATENCION', 'SUPERVISOR_POSTVENTA', 'COMERCIAL']}><NuevoCaso /></Protegida>} />
            <Route path="/atencion/configuracion" element={<Protegida roles={['SUPERVISOR_POSTVENTA', 'GERENCIA_COMERCIAL']}><ConfigAtencion /></Protegida>} />
            <Route path="/atencion/:id" element={<Protegida roles={R.atencion}><DetalleCaso /></Protegida>} />
            <Route path="/notificaciones" element={<Protegida roles={R.notificaciones}><Notificaciones /></Protegida>} />
            <Route path="/dashboard" element={<Protegida roles={R.dashboard}><Dashboard /></Protegida>} />
            {DEMO_HABILITADA && <Route path="/laboratorio" element={<Protegida roles={R.lab}><Laboratorio /></Protegida>} />}
            <Route path="*" element={<div className="alerta alerta-ambar">Página no encontrada.</div>} />
          </Routes>
        </main>
        <footer className="pie" data-testid="pie">
          <span>Última respuesta: {ultima ? <><b data-testid="instancia-ultima">{ultima.instancia}</b> · {ultima.ms.toFixed(0)} ms · <span className="mono">{ultima.ruta.split('?')[0]}</span></> : '—'}</span>
          <span>API: {info ? `${info.instancia} (activa ${info.activaSegundos} s)` : 'sin conexión'}</span>
          <span>Entrada HTTPS por Nginx · Datos ficticios · Proveedores externos simulados</span>
        </footer>
      </div>
    </div>
  );
}
