import React from 'react';
import ReactDOM from 'react-dom/client';
import { BrowserRouter } from 'react-router-dom';
import { keycloak } from './auth';
import App from './App';
import './estilos.css';

const raiz = ReactDOM.createRoot(document.getElementById('root')!);
const montar = () =>
  raiz.render(
    <React.StrictMode>
      <BrowserRouter basename="/tienda">
        <App />
      </BrowserRouter>
    </React.StrictMode>,
  );

// El catálogo es público. Si el navegador ya tiene sesión en Keycloak se recupera sin pedir la contraseña.
keycloak
  .init({ onLoad: 'check-sso', pkceMethod: 'S256', checkLoginIframe: false })
  .then(() => {
    setInterval(() => { if (keycloak.authenticated) keycloak.updateToken(60).catch(() => {}); }, 30_000);
    montar();
  })
  .catch(() => montar());
