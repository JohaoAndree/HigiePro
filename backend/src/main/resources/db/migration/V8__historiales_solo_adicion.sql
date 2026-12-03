-- HigiePro · V8: historiales de solo adición (ESCC-14, 4.6.3 "Historiales Inmutables").
-- Cualquier UPDATE, DELETE o TRUNCATE sobre estas tablas es rechazado por el motor.
CREATE OR REPLACE FUNCTION integracion.rechazar_modificacion_historial() RETURNS trigger
LANGUAGE plpgsql AS $$
BEGIN
    RAISE EXCEPTION 'La tabla %.% es de solo adición (append-only): operación % rechazada',
        TG_TABLE_SCHEMA, TG_TABLE_NAME, TG_OP
        USING ERRCODE = 'insufficient_privilege';
END;
$$;

DO $$
DECLARE
    t TEXT;
    tablas TEXT[] := ARRAY[
        'pedidos.historial_estado_pedido',
        'atencion.historial_estado_caso',
        'atencion.respuesta_caso',
        'crm.interaccion_cliente',
        'crm.historial_cliente',
        'notificaciones.bitacora_envio',
        'seguridad.bitacora_acceso'
    ];
BEGIN
    FOREACH t IN ARRAY tablas LOOP
        EXECUTE format('CREATE TRIGGER tr_solo_adicion BEFORE UPDATE OR DELETE ON %s FOR EACH ROW EXECUTE FUNCTION integracion.rechazar_modificacion_historial()', t);
        EXECUTE format('CREATE TRIGGER tr_solo_adicion_truncate BEFORE TRUNCATE ON %s FOR EACH STATEMENT EXECUTE FUNCTION integracion.rechazar_modificacion_historial()', t);
    END LOOP;
END;
$$;
