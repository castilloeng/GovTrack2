// Genera un token Bearer para probar la app móvil SIN el login (que sigue pendiente).
// Es el mismo JWT HS256 de la cookie de sesión: se firma con SESSION_SECRET y lleva el id del usuario.
//
//   node scripts/token_movil.mjs <usuario_id> [dias]            (lee SESSION_SECRET de .dev.vars)
//   SESSION_SECRET=... node scripts/token_movil.mjs 4 30        (para producción: ¡trátalo como una contraseña!)
//
// Cada petición vuelve a consultar `usuario`: desactivar al usuario invalida el token de inmediato.
import { createHmac } from 'node:crypto'
import { readFileSync } from 'node:fs'

const [, , uid, dias = '30'] = process.argv
if (!/^\d+$/.test(uid ?? '')) {
  console.error('Uso: node scripts/token_movil.mjs <usuario_id> [dias]')
  process.exit(1)
}

let secreto = process.env.SESSION_SECRET
if (!secreto) {
  try {
    secreto = readFileSync(new URL('../.dev.vars', import.meta.url), 'utf8').match(/^SESSION_SECRET=(.+)$/m)?.[1]?.trim()
  } catch {
    // sin .dev.vars
  }
}
if (!secreto) {
  console.error('Falta SESSION_SECRET (variable de entorno o .dev.vars).')
  process.exit(1)
}

const b64 = (o) => Buffer.from(JSON.stringify(o)).toString('base64url')
const cuerpo = `${b64({ alg: 'HS256', typ: 'JWT' })}.${b64({ uid: Number(uid), exp: Math.floor(Date.now() / 1000) + Number(dias) * 86400 })}`
console.log(`${cuerpo}.${createHmac('sha256', secreto).update(cuerpo).digest('base64url')}`)
