import React from 'react';
import ReactDOM from 'react-dom/client';
import { BrowserRouter } from 'react-router-dom';
import { keycloak } from './auth';
import App from './App';
import './estilos.css';

const raiz = ReactDOM.createRoot(document.getElementById('root')!);
raiz.render(<div className="login-centro">Conectando con el proveedor de identidad (Keycloak)…</div>);

keycloak
  .init({ onLoad: 'login-required', pkceMethod: 'S256', checkLoginIframe: false })
  .then(() => {
    setInterval(() => { keycloak.updateToken(60).catch(() => keycloak.login()); }, 30_000);
    raiz.render(
      <React.StrictMode>
        <BrowserRouter>
          <App />
        </BrowserRouter>
      </React.StrictMode>,
    );
  })
  .catch((e) => {
    raiz.render(<div className="login-centro">No se pudo iniciar sesión con Keycloak ({String(e?.error ?? e)}). ¿Está activo el servicio higiepro-auth?</div>);
  });
