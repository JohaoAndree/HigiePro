import { useState } from 'react';
import { Link, useNavigate } from 'react-router-dom';
import { api, ApiError } from '../../api';
import { ErrorApi, Seccion } from '../../ui';

const VACIO = { tipoCliente: 'B2B', tipoDocumento: 'RUC', numeroDocumento: '', razonSocial: '', nombreComercial: '', telefono: '', correo: '', direccion: '', ciudad: 'LIMA',
  aceptaPromociones: false, contactoNombre: '', contactoCargo: '', contactoTelefono: '', contactoCorreo: '' };

/** Validación en el navegador (ayuda al usuario); el backend vuelve a validar todo (RF1.1). */
function validar(v: typeof VACIO) {
  const e: Record<string, string> = {};
  if (!v.numeroDocumento) e.numeroDocumento = 'El documento es obligatorio';
  else if (v.tipoDocumento === 'RUC' && !/^(10|15|17|20)\d{9}$/.test(v.numeroDocumento)) e.numeroDocumento = 'RUC de 11 dígitos que empiece con 10, 15, 17 o 20';
  else if (v.tipoDocumento === 'DNI' && !/^\d{8}$/.test(v.numeroDocumento)) e.numeroDocumento = 'DNI de 8 dígitos';
  if (!v.razonSocial.trim()) e.razonSocial = v.tipoCliente === 'B2B' ? 'La razón social es obligatoria' : 'El nombre completo es obligatorio';
  if (!v.telefono.trim()) e.telefono = 'El teléfono es obligatorio';
  else if (!/^\+?[0-9 ]{7,20}$/.test(v.telefono)) e.telefono = 'Use solo dígitos, espacios y +';
  if (!v.correo.trim()) e.correo = 'El correo es obligatorio';
  else if (!/^[^@\s]+@[^@\s]+\.[^@\s]+$/.test(v.correo)) e.correo = 'Correo inválido';
  if (!v.direccion.trim()) e.direccion = 'La dirección es obligatoria';
  return e;
}

export default function NuevoCliente() {
  const navegar = useNavigate();
  const [v, setV] = useState(VACIO);
  const [errores, setErrores] = useState<Record<string, string>>({});
  const [error, setError] = useState<any>(null);
  const [enviando, setEnviando] = useState(false);
  const campo = (k: keyof typeof VACIO) => ({ value: v[k] as any, onChange: (e: any) => setV({ ...v, [k]: e.target.value }), 'aria-invalid': !!errores[k], 'data-testid': `campo-${k}` });
  const guardar = async (e: any) => {
    e.preventDefault();
    const ev = validar(v);
    setErrores(ev);
    if (Object.keys(ev).length) return;
    setEnviando(true);
    setError(null);
    try {
      const r = await api('/api/crm/clientes', { metodo: 'POST', cuerpo: {
        tipoCliente: v.tipoCliente, tipoDocumento: v.tipoDocumento, numeroDocumento: v.numeroDocumento.trim(), razonSocial: v.razonSocial, nombreComercial: v.nombreComercial,
        telefono: v.telefono, correo: v.correo, direccion: v.direccion, ciudad: v.ciudad, aceptaPromociones: v.aceptaPromociones,
        contacto: v.contactoNombre ? { nombre: v.contactoNombre, cargo: v.contactoCargo, telefono: v.contactoTelefono, correo: v.contactoCorreo || undefined } : undefined } });
      navegar(`/clientes/${r.id}?nuevo=1`);
    } catch (ex) {
      const a = ex as ApiError;
      if (a.detalle?.campos) setErrores(a.detalle.campos);
      setError(ex);
    } finally {
      setEnviando(false);
    }
  };
  const dup = (error as ApiError)?.codigo === 'CLIENTE_DUPLICADO' ? (error as ApiError).detalle : null;
  return (
    <>
      <h1>Registrar cliente (RF1.1)</h1>
      <Seccion titulo="Datos de identificación y contacto">
        <form onSubmit={guardar} noValidate data-testid="form-cliente">
          <div className="formulario">
            <div className="campo"><label className="requerido">Tipo de cliente</label>
              <select {...campo('tipoCliente')} onChange={(e) => setV({ ...v, tipoCliente: e.target.value, tipoDocumento: e.target.value === 'B2B' ? 'RUC' : 'DNI' })}>
                <option value="B2B">B2B · empresa o institución</option><option value="B2C">B2C · persona / pequeño negocio</option>
              </select></div>
            <div className="campo"><label className="requerido">Tipo de documento</label>
              <select {...campo('tipoDocumento')} disabled={v.tipoCliente === 'B2B'}><option>RUC</option><option>DNI</option><option>CE</option></select></div>
            <div className="campo"><label className="requerido">Número de documento</label><input {...campo('numeroDocumento')} inputMode="numeric" maxLength={12} />
              {errores.numeroDocumento && <span className="error" data-testid="error-numeroDocumento">{errores.numeroDocumento}</span>}</div>
            <div className="campo"><label className="requerido">{v.tipoCliente === 'B2B' ? 'Razón social' : 'Nombre completo'}</label><input {...campo('razonSocial')} />
              {errores.razonSocial && <span className="error" data-testid="error-razonSocial">{errores.razonSocial}</span>}</div>
            <div className="campo"><label>Nombre comercial</label><input {...campo('nombreComercial')} /></div>
            <div className="campo"><label className="requerido">Teléfono</label><input {...campo('telefono')} placeholder="+51 9xx xxx xxx" />
              {errores.telefono && <span className="error" data-testid="error-telefono">{errores.telefono}</span>}</div>
            <div className="campo"><label className="requerido">Correo</label><input {...campo('correo')} type="email" placeholder="compras@empresa.example" />
              {errores.correo && <span className="error" data-testid="error-correo">{errores.correo}</span>}</div>
            <div className="campo campo-ancho"><label className="requerido">Dirección</label><input {...campo('direccion')} />
              {errores.direccion && <span className="error" data-testid="error-direccion">{errores.direccion}</span>}</div>
            <div className="campo"><label className="requerido">Sede que lo atiende</label><select {...campo('ciudad')}><option>LIMA</option><option>AREQUIPA</option></select></div>
            <div className="campo"><label>Comunicaciones promocionales (Ley 29733)</label>
              <label style={{ fontWeight: 400 }}><input type="checkbox" checked={v.aceptaPromociones} onChange={(e) => setV({ ...v, aceptaPromociones: e.target.checked })} /> El cliente acepta recibir promociones</label></div>
            {v.tipoCliente === 'B2B' && (<>
              <div className="campo"><label>Contacto principal</label><input {...campo('contactoNombre')} placeholder="Nombre" /></div>
              <div className="campo"><label>Cargo</label><input {...campo('contactoCargo')} /></div>
              <div className="campo"><label>Teléfono del contacto</label><input {...campo('contactoTelefono')} /></div>
              <div className="campo"><label>Correo del contacto</label><input {...campo('contactoCorreo')} /></div>
            </>)}
          </div>
          <div className="acciones" style={{ marginTop: 14 }}>
            <button className="btn" type="submit" disabled={enviando} data-testid="guardar-cliente">{enviando ? 'Guardando…' : 'Registrar cliente'}</button>
            <Link className="btn btn-sec" to="/clientes">Cancelar</Link>
            <span className="tenue">Los campos con * son obligatorios.</span>
          </div>
        </form>
        <div style={{ marginTop: 12 }}>
          <ErrorApi error={error} />
          {dup && <Link to={`/clientes/${dup.clienteId}`} data-testid="ver-duplicado">Ver el cliente ya registrado ({dup.codigo})</Link>}
        </div>
      </Seccion>
    </>
  );
}
