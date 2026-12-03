/**
 * Roles que habilitan cada módulo en la interfaz (el backend vuelve a verificar cada operación).
 * Vive en su propio módulo para evitar el ciclo App ↔ páginas: una página que leyera estos valores al cargarse
 * desde App.tsx fallaría con "Cannot access … before initialization" en la versión compilada.
 */
export const R = {
  crm: ['COMERCIAL', 'SUPERVISOR_VENTAS', 'GERENCIA_COMERCIAL', 'GERENCIA_GENERAL', 'ATENCION', 'SUPERVISOR_POSTVENTA', 'FINANZAS'],
  segmentacion: ['COMERCIAL', 'SUPERVISOR_VENTAS', 'GERENCIA_COMERCIAL', 'GERENCIA_GENERAL'],
  pedidos: ['COMERCIAL', 'SUPERVISOR_VENTAS', 'ALMACEN', 'FINANZAS', 'ATENCION', 'SUPERVISOR_POSTVENTA', 'GERENCIA_COMERCIAL', 'GERENCIA_GENERAL'],
  atencion: ['ATENCION', 'SUPERVISOR_POSTVENTA', 'COMERCIAL', 'SUPERVISOR_VENTAS', 'GERENCIA_COMERCIAL', 'GERENCIA_GENERAL'],
  notificaciones: ['COMERCIAL', 'SUPERVISOR_VENTAS', 'ATENCION', 'SUPERVISOR_POSTVENTA', 'GERENCIA_COMERCIAL', 'GERENCIA_GENERAL'],
  dashboard: ['GERENCIA_GENERAL', 'GERENCIA_COMERCIAL'],
  lab: ['DEMO_TECNICO'],
};
