import { Link } from 'react-router-dom';
import { tiene, usuario } from '../auth';
import { R } from '../permisos';

const DEMO_HABILITADA = import.meta.env.VITE_DEMO_HABILITADA === 'true';

const ACCESOS: [string, string, string, string[], string][] = [
  ['/clientes', '👥 Clientes (CRM)', 'Buscar, registrar y consultar la ficha 360° (P-01).', R.crm, 'RF1.1–RF1.10'],
  ['/segmentacion', '🎯 Segmentación y campañas', 'Criterios configurables y promociones con consentimiento (P-02).', R.segmentacion, 'RF1.8, RF5.4'],
  ['/pedidos', '📦 Pedidos', 'Registrar, confirmar con reserva atómica y seguir el estado (P-03).', R.pedidos, 'RF2.1–RF2.10'],
  ['/productos', '🧴 Productos y stock', 'Físico (legado), reservado y disponible por sede.', R.pedidos, 'RF2.4'],
  ['/atencion', '🎧 Atención al cliente', 'Consultas, reclamos (Libro), incidencias y devoluciones (P-04).', R.atencion, 'RF3.1–RF3.10'],
  ['/notificaciones', '🔔 Notificaciones', 'Encoladas, reintentos y entregas con su bitácora (P-07).', R.notificaciones, 'RF5.1–RF5.5'],
  ['/dashboard', '📊 Dashboard', 'Indicadores con registros de origen y conciliación (P-08).', R.dashboard, 'RF5.6–RF5.10'],
  ['/laboratorio', '🧪 Laboratorio técnico', 'Escenarios de calidad con evidencia (solo demo local).', R.lab, 'ESCC'],
];

export default function Inicio() {
  const u = usuario();
  return (
    <>
      <div>
        <h1>Hola, {u.nombre || u.usuario}</h1>
        <p className="tenue">Elija un módulo. El menú muestra solo lo que su rol permite; el backend vuelve a verificar cada operación.</p>
      </div>
      <div className="cuadricula">
        {ACCESOS.filter(([a, , , rs]) => (a !== '/laboratorio' || DEMO_HABILITADA) && tiene(...rs)).map(([a, t, d, , rf]) => (
          <Link key={a} to={a} className="tarjeta" style={{ textDecoration: 'none', color: 'inherit' }} data-testid={`acceso-${a.slice(1)}`}>
            <h3>{t}</h3>
            <p className="tenue">{d}</p>
            <span className="chip chip-gris">{rf}</span>
          </Link>
        ))}
      </div>
    </>
  );
}
