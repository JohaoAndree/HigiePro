// Verificaciones en PostgreSQL con un rol de SOLO LECTURA (higiepro_lectura). Las escrituras de negocio pasan por la API.
import pg from 'pg';

const pool = new pg.Pool({ connectionString: process.env.LAB_PG_URL || 'postgres://higiepro_lectura:lectura_local_2026@higiepro-db:5432/higiepro', max: 5 });

/** Ejecuta la consulta y devuelve { sql, parametros, filas } para adjuntarla tal cual a la evidencia. */
export async function consultar(sql, parametros = []) {
  const r = await pool.query(sql, parametros);
  return { sql: sql.replace(/\s+/g, ' ').trim(), parametros, filas: r.rows };
}

export async function una(sql, parametros = []) {
  const r = await pool.query(sql, parametros);
  return r.rows[0] || null;
}

export async function filas(sql, parametros = []) {
  return (await pool.query(sql, parametros)).rows;
}

/**
 * Comprueba la política de solo adición intentando un UPDATE dentro de una transacción que SIEMPRE se revierte.
 * Requiere el usuario de la aplicación (solo para esta verificación); si el disparador falta, el ROLLBACK evita cambios.
 */
export async function probarSoloAdicion(tabla, id) {
  const url = process.env.LAB_PG_URL_APP;
  if (!url) return { ejecutado: false, motivo: 'LAB_PG_URL_APP no configurada' };
  const c = new pg.Client({ connectionString: url });
  await c.connect();
  try {
    await c.query('BEGIN');
    try {
      await c.query(`UPDATE ${tabla} SET fecha_hora = fecha_hora WHERE id = $1`, [id]);
      return { ejecutado: true, rechazado: false, mensaje: 'El UPDATE NO fue rechazado (revisar disparador)' };
    } catch (e) {
      return { ejecutado: true, rechazado: true, mensaje: e.message };
    } finally {
      await c.query('ROLLBACK').catch(() => {});
    }
  } finally {
    await c.end();
  }
}
