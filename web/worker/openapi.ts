// Especificación OpenAPI 3.1 de la API (/api/*). Se sirve en GET /api/openapi.json y se consulta en
// Administración → API (/api-docs). REGLA: toda ruta nueva o modificada se documenta aquí en el mismo
// cambio; /api/openapi.json lista en `x-sin-documentar` las rutas del Worker que falten.

type Obj = Record<string, unknown>

const ref = (nombre: string) => ({ $ref: `#/components/schemas/${nombre}` })
const json = (schema: Obj, description = 'OK') => ({ description, content: { 'application/json': { schema } } })
const cuerpo = (schema: Obj) => ({ required: true, content: { 'application/json': { schema } } })
const err = (description: string) => json(ref('Error'), description)

const path = (name: string, description: string, schema: Obj = { type: 'integer', minimum: 1 }) => ({ name, in: 'path', required: true, description, schema })
const query = (name: string, description: string, schema: Obj = { type: 'string' }) => ({ name, in: 'query', required: false, description, schema })

const MID = path('mid', 'Id del municipio.')
const SID = path('id', 'Id de la sección.')
const PID = path('id', 'Id de la persona.')
const AID = path('id', 'Id de la asignación.')
const UID = path('id', 'Id del usuario.')
const SOLO_ADMIN = { '401': err('No autenticado.'), '403': err('El usuario no es ADMIN.') }
const FILTROS_PERSONA = [
  query('q', 'Parte del nombre o del teléfono (desde 3 dígitos).'),
  query('seccion', 'Número de sección.', { type: 'integer' }),
]
const PAGINA = [
  query('pagina', 'Página (desde 1).', { type: 'integer', minimum: 1, default: 1 }),
  query('limite', 'Filas por página.', { type: 'integer', minimum: 1, maximum: 100, default: 50 }),
]

/** Respuestas de error comunes a las rutas de escritura. */
const ESCRITURA = {
  '400': err('Datos inválidos.'),
  '401': err('No autenticado.'),
  '403': err('Rol CONSULTA o sin acceso al municipio.'),
}
const LECTURA_MUNICIPIO = { '401': err('No autenticado.'), '403': err('El usuario no tiene acceso al municipio.') }
const SIN_SESION = { '401': err('No autenticado.') }
const redireccion = (description: string) => ({ description, headers: { Location: { schema: { type: 'string' } } } })

const Ok = { type: 'object', properties: { ok: { type: 'boolean', const: true } }, required: ['ok'] }
const nullable = (type: string, extra: Obj = {}) => ({ type: [type, 'null'], ...extra })
const int = { type: 'integer' }

export const openapi = {
  openapi: '3.1.0',
  info: {
    title: 'GovTrack API',
    version: '0.1.0',
    description:
      'API del Worker de GovTrack (Cloudflare Workers + D1). Todas las respuestas son JSON; los errores responden `{ "error": "mensaje" }` con su código HTTP.\n\n' +
      '**Autenticación:** login con Google (`/auth/login`). La sesión es la cookie HttpOnly `gt_sesion` (7 días); en local, `USUARIO_PRUEBA_EMAIL` ' +
      'entra sin Google. El usuario debe estar dado de alta y activo en la tabla `usuario`. Todas las rutas exigen sesión salvo `/health`, ' +
      '`/configuracion` (GET) y `/auth/*`. Las escrituras exigen ADMIN o CAPTURISTA (el tema, solo ADMIN); un usuario que no es ADMIN solo accede a sus municipios.\n\n' +
      '**App móvil:** manda un JWT como `Authorization: Bearer <token>`. Se obtiene canjeando en `POST /movil/activar` el código de invitación que el ADMIN genera para el líder (Usuarios → Teléfonos); el token dura 90 días y queda ligado a ese teléfono, que el ADMIN puede revocar. En local también sirve el de `scripts/token_movil.mjs`. ' +
      'Un usuario con rol **LIDER** solo puede usar `/me`, `/municipios` y `/movil/*`; el resto de la API responde 403. Un LIDER se guarda como CAPTURISTA con `solo_movil = 1`.',
  },
  servers: [{ url: '/api' }],
  // Todas las rutas exigen la cookie de sesión salvo las que declaran `security: []`.
  security: [{ sesion: [] }, { bearer: [] }],
  tags: [
    { name: 'General', description: 'Estado del servicio, usuario y catálogos.' },
    { name: 'Autenticación', description: 'Login con Google (OpenID Connect) y cierre de sesión.' },
    { name: 'Configuración', description: 'Ajustes globales del sitio.' },
    { name: 'Secciones', description: 'Secciones electorales, casillas y resultados.' },
    { name: 'Colonias', description: 'Colonias y su relación con las secciones.' },
    { name: 'Panel', description: 'Indicadores del municipio, resultados y actividad reciente.' },
    { name: 'Prioridad', description: 'Si la estructura del partido propio alcanza por sí sola los votos para ganar cada sección.' },
    { name: 'Equipo', description: 'Equipo de promoción: coordinadores de sección, líderes territoriales y promotores. Solo ADMIN (el coordinador general).' },
    { name: 'Usuarios', description: 'Usuarios del sitio, su rol y sus municipios. Solo ADMIN. No se borran: se desactivan.' },
    { name: 'Captura móvil', description: 'Lo que usa la app Android: catálogos para capturar sin conexión, alta de ciudadanos, subida de fotos y firma, y los registros del propio líder.' },
    { name: 'Ciudadanos', description: 'Revisión del padrón de ciudadanos desde el sitio (ADMIN y CAPTURISTA). Trae datos personales sensibles.' },
    { name: 'Estructura', description: 'Personas (padrón), operadores, enlaces y asignaciones. El rol se deduce de las relaciones.' },
  ],
  components: {
    securitySchemes: {
      sesion: { type: 'apiKey', in: 'cookie', name: 'gt_sesion', description: 'Cookie de sesión que crea `/auth/callback` tras el login con Google.' },
      bearer: { type: 'http', scheme: 'bearer', bearerFormat: 'JWT', description: 'El mismo JWT de la cookie de sesión, para la app móvil.' },
    },
    schemas: {
      Error: { type: 'object', properties: { error: { type: 'string' } }, required: ['error'] },
      Rol: {
        type: 'string',
        enum: ['ADMIN', 'CAPTURISTA', 'CONSULTA', 'LIDER'],
        description: 'LIDER solo usa la app móvil (captura ciudadanos y ve los suyos).',
      },
      Usuario: {
        type: 'object',
        properties: {
          id: int,
          email: { type: 'string', format: 'email' },
          nombre: { type: 'string' },
          rol: ref('Rol'),
          captura_manual: { type: 'boolean', description: 'Puede usar "Ingresar manualmente (sin OCR)" en la app. Por omisión false.' },
        },
        required: ['id', 'email', 'nombre', 'rol', 'captura_manual'],
      },
      UsuarioFila: {
        type: 'object',
        properties: {
          id: int,
          email: { type: 'string', format: 'email' },
          nombre: { type: 'string' },
          rol: ref('Rol'),
          activo: { type: 'boolean' },
          captura_manual: { type: 'boolean', description: 'Puede capturar sin fotos de la INE desde la app (opción "Ingresar manualmente").' },
          vinculado: { type: 'boolean', description: 'Ya entró con Google (tiene `google_sub`); su email ya no se puede cambiar.' },
          ultimo_acceso: nullable('string', { format: 'date-time' }),
          created_at: { type: 'string', format: 'date-time' },
          municipios: {
            type: 'array',
            description: 'Municipios permitidos. Vacío para ADMIN (ve todos).',
            items: { type: 'object', properties: { id: int, nombre: { type: 'string' } } },
          },
        },
        required: ['id', 'email', 'nombre', 'rol', 'activo', 'vinculado', 'municipios'],
      },
      Integrante: {
        type: 'object',
        properties: {
          id: int,
          nivel: { type: 'string', enum: ['COORDINADOR_SECCION', 'LIDER_TERRITORIAL', 'PROMOTOR'] },
          nombre: { type: 'string' },
          telefono: { type: 'string' },
          superior_id: nullable('integer'),
          usuario_id: { ...nullable('integer'), description: 'Su usuario de la app (rol LIDER), si tiene acceso.' },
          capturados: { type: 'integer', description: 'Promovidos que registró (solo en el listado).' },
          telefonos: { type: 'integer', description: 'Teléfonos activos (solo en el listado).' },
          codigos: { type: 'integer', description: 'Códigos de invitación sin canjear (solo en el listado).' },
          secciones: { type: 'array', items: { type: 'integer' }, description: 'Números de sección que opera (solo coordinadores de sección; una sección tiene un solo coordinador).' },
        },
        required: ['id', 'nivel', 'nombre', 'telefono', 'superior_id', 'usuario_id'],
      },
      UsuarioEntrada: {
        type: 'object',
        properties: {
          email: { type: 'string', format: 'email' },
          nombre: { type: 'string' },
          rol: ref('Rol'),
          captura_manual: { type: 'boolean', description: 'Habilita la captura manual (sin OCR) en la app. Por omisión false.' },
          municipios: { type: 'array', items: int, description: 'Ids de municipio. Al menos uno salvo para ADMIN, que los ignora.' },
        },
      },
      Municipio: { type: 'object', properties: { id: int, clave_ine: nullable('integer'), nombre: { type: 'string' } }, required: ['id', 'nombre'] },
      Cargo: { type: 'string', enum: ['PRESIDENCIA', 'SENADURIA', 'DIPUTACION_FEDERAL', 'GUBERNATURA', 'DIPUTACION_LOCAL', 'AYUNTAMIENTO'] },
      Proceso: {
        type: 'object',
        properties: {
          id: int,
          anio: int,
          nombre: { type: 'string' },
          elecciones: { type: 'array', items: { type: 'object', properties: { id: int, cargo: ref('Cargo') } } },
        },
      },
      Tema: { type: 'string', enum: ['verde', 'azul', 'naranja', 'guinda'] },
      TipoSeccion: { type: ['string', 'null'], enum: ['URBANA', 'RURAL', 'MIXTA', null] },
      SeccionFila: {
        type: 'object',
        properties: {
          id: int,
          numero: int,
          tipo: ref('TipoSeccion'),
          sector: nullable('string'),
          colonias: { ...int, description: 'Colonias de la sección.' },
          colonias_cubiertas: { ...int, description: 'Colonias con al menos un operador.' },
          operadores: int,
          personas: { ...int, description: 'Personas movilizadas.' },
          equipo: { ...int, description: 'Coordinador de sección más sus líderes territoriales y promotores (toda su rama).' },
          promovidos: { ...int, description: 'Promovidos registrados con la app cuya sección de la INE es esta.' },
          casillas: { ...int, description: 'Casillas del proceso.' },
          ln: { ...int, description: 'Lista nominal del proceso.' },
        },
      },
      SeccionDetalle: {
        type: 'object',
        properties: {
          id: int,
          numero: int,
          tipo: ref('TipoSeccion'),
          sector: nullable('string'),
          municipio_id: int,
          municipio: { type: 'string' },
          colonias: int,
          colonias_cubiertas: int,
          operadores: int,
          personas: int,
          proceso_id: nullable('integer'),
          casillas: int,
          ln: int,
          lista_casillas: {
            type: 'array',
            items: { type: 'object', properties: { id: int, tipo: { type: 'string', examples: ['B', 'C1', 'E1'] }, ln: nullable('integer'), ubicacion: nullable('string') } },
          },
          elecciones: { type: 'array', items: ref('EleccionResultados') },
        },
      },
      EleccionResultados: {
        type: 'object',
        description: 'Tabla de votos de una elección: una columna por partido y una fila por casilla.',
        properties: {
          id: int,
          cargo: ref('Cargo'),
          partidos: { type: 'array', items: { type: 'string' }, description: 'Siglas, en el orden de `votos`.' },
          casillas: {
            type: 'array',
            items: { type: 'object', properties: { casilla: { type: 'string' }, ln: int, votos: { type: 'array', items: int } } },
          },
        },
      },
      ColoniaDeSeccion: {
        type: 'object',
        properties: {
          id: int,
          nombre: { type: 'string' },
          tipo_asentamiento: nullable('string'),
          cp: nullable('string', { pattern: '^\\d{5}$' }),
          operadores: int,
          personas: int,
          otras_secciones: { type: 'array', items: int, description: 'Números de las otras secciones a las que pertenece.' },
          enlaces: { type: 'array', items: { type: 'object', properties: { id: int, nombre: { type: 'string' } } } },
        },
      },
      ColoniaFila: {
        type: 'object',
        properties: {
          id: int,
          nombre: { type: 'string' },
          tipo_asentamiento: nullable('string'),
          cp: nullable('string'),
          operadores: int,
          personas: int,
          secciones: { type: 'array', items: { type: 'object', properties: { id: int, numero: int } } },
        },
      },
      EventoHistorial: {
        type: 'object',
        properties: {
          tipo: { type: 'string', enum: ['alta', 'baja'] },
          fecha: { type: 'string', format: 'date-time' },
          colonia: { type: 'string' },
          operador: { type: 'string' },
          usuario: nullable('string'),
        },
      },
      Panel: {
        type: 'object',
        properties: {
          secciones: { ...int, description: 'Secciones del municipio.' },
          secciones_cubiertas: { ...int, description: 'Secciones con al menos una asignación vigente.' },
          operadores: { ...int, description: 'Personas activas con asignaciones vigentes o enlaces.' },
          colonias: { ...int, description: 'Colonias con al menos una asignación vigente.' },
          enlaces: { ...int, description: 'Personas activas que son enlace de algún operador activo.' },
          personas: { ...int, description: 'Personas movilizadas.' },
          ln: { ...int, description: 'Lista nominal del municipio en el proceso.' },
          proceso_id: nullable('integer'),
          elecciones: {
            type: 'array',
            items: {
              type: 'object',
              description: 'Votación total del municipio en una elección del proceso.',
              properties: {
                id: int,
                cargo: ref('Cargo'),
                ln: { ...int, description: 'Lista nominal de las casillas con resultados (base de la participación).' },
                votos: { ...int, description: 'Suma de votos de todos los partidos.' },
                partidos: { type: 'array', description: 'De mayor a menor votación.', items: { type: 'object', properties: { siglas: { type: 'string' }, votos: int } } },
              },
            },
          },
        },
      },
      EventoActividad: {
        type: 'object',
        description: 'Alta o baja de asignación (`seccion`, `colonia`, `operador`; las bajas traen `sin_operador`) o importación (`archivo`, `destino`, `filas_ok`, `filas_error`).',
        properties: {
          tipo: { type: 'string', enum: ['alta', 'baja', 'importacion'] },
          fecha: { type: 'string', format: 'date-time' },
          usuario: nullable('string'),
          seccion: int,
          colonia: { type: 'string' },
          operador: { type: 'string' },
          sin_operador: { type: 'boolean', description: 'Solo en bajas: la sección no tiene hoy ningún operador.' },
          archivo: { type: 'string' },
          destino: { type: 'string' },
          filas_ok: int,
          filas_error: int,
        },
        required: ['tipo', 'fecha'],
      },
      ColoniaEntrada: {
        type: 'object',
        description: 'Los textos se normalizan a mayúsculas, como el catálogo del INE.',
        properties: {
          nombre: { type: 'string' },
          tipo_asentamiento: nullable('string', { examples: ['COLONIA', 'FRACCIONAMIENTO', 'EJIDO'] }),
          cp: nullable('string', { pattern: '^\\d{5}$' }),
        },
      },
      PersonaBreve: {
        type: 'object',
        properties: { id: int, nombre: { type: 'string' }, telefono: nullable('string', { pattern: '^\\d{10}$' }) },
      },
      OperadorFila: {
        type: 'object',
        properties: {
          id: int,
          nombre: { type: 'string' },
          telefono: nullable('string'),
          enlaces: { type: 'array', items: ref('PersonaBreve'), description: '1 o 2, en orden.' },
          colonias: { ...int, description: 'Asignaciones vigentes (sección + colonia).' },
          personas: { ...int, description: 'Personas movilizadas en total.' },
          enlace_de: { ...int, description: 'Operadores activos de los que también es enlace.' },
        },
      },
      EnlaceFila: {
        type: 'object',
        properties: {
          id: int,
          nombre: { type: 'string' },
          telefono: nullable('string'),
          operadores: int,
          colonias: { ...int, description: 'Pares sección + colonia distintos de sus operadores.' },
          personas: int,
        },
      },
      Asignacion: {
        type: 'object',
        properties: {
          id: int,
          seccion_id: int,
          seccion: { ...int, description: 'Número de sección.' },
          colonia_id: int,
          colonia: { type: 'string' },
          num_personas: int,
          observaciones: nullable('string'),
        },
      },
      AsignacionFila: {
        type: 'object',
        properties: {
          id: int,
          seccion_id: int,
          seccion: { ...int, description: 'Número de sección.' },
          colonia_id: int,
          colonia: { type: 'string' },
          operador_id: int,
          operador: { type: 'string' },
          telefono: nullable('string', { description: 'Teléfono del operador.' }),
          enlaces: { type: 'array', items: ref('PersonaBreve'), description: '0, 1 o 2, en orden.' },
          num_personas: int,
          observaciones: nullable('string'),
          created_at: { type: 'string', format: 'date-time' },
          deleted_at: nullable('string', { format: 'date-time', description: 'Solo con `estado=bajas`.' }),
        },
      },
      ColoniaSinOperador: {
        type: 'object',
        description: 'Par sección + colonia sin asignación vigente.',
        properties: { seccion_id: int, seccion: { ...int, description: 'Número de sección.' }, colonia_id: int, colonia: { type: 'string' } },
      },
      PersonaSinAsignar: {
        type: 'object',
        properties: { id: int, nombre: { type: 'string' }, telefono: nullable('string'), created_at: { type: 'string', format: 'date-time' } },
      },
      PersonaDetalle: {
        type: 'object',
        properties: {
          id: int,
          nombre: { type: 'string' },
          telefono: nullable('string'),
          municipio_id: int,
          deleted_at: nullable('string', { format: 'date-time' }),
          enlaces: { type: 'array', items: ref('PersonaBreve') },
          asignaciones: { type: 'array', items: ref('Asignacion'), description: 'Solo las vigentes.' },
          enlace_de: { type: 'array', items: { type: 'object', properties: { id: int, nombre: { type: 'string' } } }, description: 'Operadores activos de los que es enlace.' },
        },
      },
      Partido: {
        type: 'object',
        properties: { id: int, siglas: { type: 'string' }, nombre: nullable('string') },
        required: ['id', 'siglas', 'nombre'],
      },
      CategoriaPrioridad: {
        type: 'string',
        enum: ['prioridad', 'reforzar', 'abrir', 'cubierta', 'apuesta', 'bastion'],
        description:
          'En orden de prioridad. Banda del margen registrado (`ganada` > +`margen`, `competida`, `perdida` < −`margen`) × si la estructura cubre los votos para ganar. ' +
          'No cubre: `prioridad` (competida), `reforzar` (ganada), `abrir` (perdida). Cubre: `cubierta` (competida), `apuesta` (perdida), `bastion` (ganada).',
      },
      PrioridadFila: {
        type: 'object',
        properties: {
          id: int,
          numero: { ...int, description: 'Número de sección.' },
          categoria: ref('CategoriaPrioridad'),
          votos: { ...int, description: 'Votos totales de la elección registrada en la sección.' },
          propio: { ...int, description: 'Votos del partido propio.' },
          rival: nullable('string', { description: 'Siglas del partido más votado distinto del propio.' }),
          votos_rival: int,
          margen: { type: 'number', description: '(propio − rival) / votos × 100, en puntos, con un decimal.' },
          ganador: { type: 'string', description: 'Siglas del partido más votado (puede ser el propio).' },
          votos_ganador: int,
          para_ganar: { ...int, description: 'Votos para ganar: votos_ganador + 1.' },
          operadores: int,
          personas: { ...int, description: 'Meta: personas comprometidas para la siguiente elección (asignaciones vigentes).' },
          votos_estructura: { type: 'number', description: 'personas × efectividad.' },
          cobertura: { type: 'number', description: 'votos_estructura / para_ganar × 100. La estructura cubre la sección desde 100.' },
          necesarias: { ...int, description: 'Personas para cubrir los votos para ganar: ⌈para_ganar / efectividad⌉.' },
          faltan: { ...int, description: 'max(0, necesarias − personas).' },
          ln: { ...int, description: 'Lista nominal de la sección en el proceso.' },
        },
      },
      Prioridad: {
        type: 'object',
        properties: {
          partido_propio: nullable('string', { description: 'null si el ADMIN no lo ha elegido; entonces `filas` viene vacío.' }),
          proceso_id: nullable('integer'),
          eleccion: {
            oneOf: [{ type: 'object', properties: { id: int, cargo: { type: 'string' } } }, { type: 'null' }],
            description: 'null si el proceso no tiene resultados en el municipio.',
          },
          umbral_margen: { type: 'number' },
          efectividad: { type: 'number', description: '% de las personas comprometidas que se espera que voten por el partido.' },
          municipio: {
            oneOf: [
              {
                type: 'object',
                description: 'Totales de las secciones con resultados.',
                properties: {
                  votos: int,
                  propio: int,
                  para_ganar: int,
                  personas: int,
                  votos_estructura: { type: 'number' },
                  cobertura: { type: 'number', description: 'votos_estructura / para_ganar × 100.' },
                  secciones_cubiertas: int,
                  faltan: int,
                  ln: int,
                },
              },
              { type: 'null' },
            ],
          },
          matriz: {
            type: 'object',
            description: 'Por categoría (sin filtrar por `categoria`): secciones, lista nominal, meta y personas que faltan.',
            additionalProperties: { type: 'object', properties: { secciones: int, ln: int, personas: int, faltan: int } },
          },
          sin_resultados: { ...int, description: 'Secciones sin votos en la elección; no entran en la matriz.' },
          total: { ...int, description: 'Filas que cumplen el filtro.' },
          filas: { type: 'array', items: ref('PrioridadFila') },
        },
      },
      PersonaEntrada: {
        type: 'object',
        description: 'El nombre se guarda en mayúsculas; el teléfono, como 10 dígitos (se ignoran espacios y guiones) y es único entre personas activas.',
        properties: { nombre: { type: 'string' }, telefono: nullable('string', { examples: ['962 118 4402'] }) },
      },
      Estatus: { type: 'string', enum: ['SIMPATIZANTE', 'MILITANTE', 'LIDERAZGO', 'INDECISO', 'BENEFICIARIO', 'REP_CASILLA', 'PROMOTOR', 'VOLUNTARIO'] },
      TipoArchivo: { type: 'string', enum: ['INE_FRENTE', 'INE_REVERSO', 'FOTO_CIUDADANO', 'FOTO_DOMICILIO', 'FOTO_FACHADA', 'FIRMA'] },
      CatalogoMovil: {
        type: 'object',
        description: 'Catálogos del municipio para capturar sin conexión. Las casillas son las del proceso electoral más reciente.',
        properties: {
          municipio: { type: 'object', properties: { id: int, nombre: { type: 'string' } } },
          secciones: { type: 'array', items: { type: 'object', properties: { id: int, numero: int } } },
          colonias: {
            type: 'array',
            items: {
              type: 'object',
              properties: { id: int, nombre: { type: 'string' }, cp: nullable('string'), secciones: { type: 'array', items: int, description: 'Números de sección en que está la colonia.' } },
            },
          },
          casillas: { type: 'array', items: { type: 'object', properties: { id: int, seccion: int, tipo: { type: 'string', examples: ['B', 'C1'] } } } },
        },
      },
      CiudadanoEntrada: {
        type: 'object',
        description:
          'Alta de un ciudadano. Textos en mayúsculas tal como salen de la INE. `curp` y `clave_elector` son únicas entre registros activos. ' +
          '`consentimiento_at` es el momento en que se aceptó el aviso de privacidad; `capturado_at`, la hora del celular al capturar.',
        required: ['uuid', 'municipio_id', 'nombres', 'apellido_paterno', 'consentimiento_at', 'capturado_at'],
        properties: {
          uuid: { type: 'string', format: 'uuid', description: 'Lo genera el celular: repetir la petición no duplica el registro.' },
          municipio_id: int,
          nombres: { type: 'string', maxLength: 100 },
          apellido_paterno: { type: 'string', maxLength: 100 },
          apellido_materno: nullable('string', { maxLength: 100 }),
          curp: nullable('string', { description: '18 caracteres con el formato oficial.' }),
          clave_elector: nullable('string', { description: '18 caracteres: 6 letras, 8 dígitos, H o M y 3 dígitos.' }),
          fecha_nacimiento: nullable('string', { format: 'date' }),
          sexo: nullable('string', { enum: ['H', 'M', null] }),
          domicilio: nullable('string', { maxLength: 300 }),
          seccion: nullable('integer', { description: 'Sección de la INE (número). Se enlaza al catálogo si existe en el municipio.' }),
          anio_registro: nullable('integer'),
          vigencia: nullable('integer'),
          telefono: nullable('string', { description: '10 dígitos (se ignoran espacios, guiones y paréntesis).' }),
          correo: nullable('string', { format: 'email' }),
          ocupacion: nullable('string', { maxLength: 100 }),
          colonia_id: nullable('integer', { description: 'Debe ser del municipio.' }),
          casilla_id: nullable('integer', { description: 'Debe ser del municipio.' }),
          zona: nullable('string'),
          ruta: nullable('string'),
          distrito_local: nullable('string'),
          distrito_federal: nullable('string'),
          estatus: { oneOf: [ref('Estatus'), { type: 'null' }] },
          latitud: nullable('number'),
          longitud: nullable('number', { description: 'Va junto con latitud.' }),
          precision_m: nullable('number'),
          notas: nullable('string', { maxLength: 1000 }),
          consentimiento_at: { type: 'string', format: 'date-time', description: 'ISO-8601 UTC (aaaa-mm-ddThh:mm:ssZ).' },
          capturado_at: { type: 'string', format: 'date-time', description: 'ISO-8601 UTC (aaaa-mm-ddThh:mm:ssZ).' },
        },
      },
      CiudadanoFila: {
        type: 'object',
        description: 'Un registro del padrón, para revisión en el sitio.',
        properties: {
          id: int,
          uuid: { type: 'string', format: 'uuid' },
          nombre: { type: 'string' },
          nombres: { type: 'string' },
          apellido_paterno: { type: 'string' },
          apellido_materno: nullable('string'),
          curp: nullable('string'),
          clave_elector: nullable('string'),
          fecha_nacimiento: nullable('string', { format: 'date' }),
          sexo: nullable('string'),
          domicilio: nullable('string'),
          seccion: nullable('integer'),
          anio_registro: nullable('integer'),
          vigencia: nullable('integer'),
          telefono: nullable('string'),
          correo: nullable('string'),
          ocupacion: nullable('string'),
          colonia_id: nullable('integer'),
          colonia: nullable('string'),
          casilla_id: nullable('integer'),
          casilla: nullable('string'),
          zona: nullable('string'),
          ruta: nullable('string'),
          distrito_local: nullable('string'),
          distrito_federal: nullable('string'),
          estatus: nullable('string'),
          latitud: nullable('number'),
          longitud: nullable('number'),
          precision_m: nullable('number'),
          notas: nullable('string'),
          consentimiento_at: { type: 'string', format: 'date-time' },
          capturado_at: { type: 'string', format: 'date-time' },
          created_at: { type: 'string', format: 'date-time' },
          created_by: int,
          capturista: { type: 'string', description: 'Nombre de quien lo capturó.' },
          archivos: { type: 'array', items: ref('TipoArchivo'), description: 'Archivos ya subidos.' },
        },
      },
      Enlaces: {
        type: 'array',
        items: int,
        minItems: 1,
        maxItems: 2,
        description: 'Ids de personas activas del mismo municipio, distintas del operador. El orden define enlace 1 y 2.',
      },
    },
  },
  paths: {
    '/health': {
      get: { tags: ['General'], summary: 'Estado del servicio', security: [], responses: { '200': json({ type: 'object', properties: { ok: { type: 'boolean' } } }) } },
    },
    '/auth/login': {
      get: {
        tags: ['Autenticación'],
        summary: 'Iniciar sesión con Google',
        description: 'Redirige a Google. Se abre como navegación del navegador, no con `fetch`.',
        security: [],
        parameters: [query('volver', 'Ruta local a la que volver tras el login.', { type: 'string', default: '/' })],
        responses: { '302': redireccion('A Google, o a `/login?error=config` si faltan los secretos.') },
      },
    },
    '/auth/callback': {
      get: {
        tags: ['Autenticación'],
        summary: 'Regreso de Google',
        description:
          'Valida `state` y el ID token, busca al usuario por `google_sub` o (primer login) por email, y crea la cookie `gt_sesion`. ' +
          'Si falla redirige a `/login?error=` con `cancelado`, `estado`, `google`, `no-verificado`, `sin-acceso`, `inactivo` o `config`.',
        security: [],
        parameters: [query('code', 'Código de autorización.'), query('state', 'Valor anti-CSRF.'), query('error', 'Error devuelto por Google.')],
        responses: { '302': redireccion('A la ruta `volver` con sesión, o a `/login?error=…`.') },
      },
    },
    '/auth/logout': {
      post: { tags: ['Autenticación'], summary: 'Cerrar sesión', description: 'Borra la cookie de sesión.', security: [], responses: { '204': { description: 'Sesión cerrada.' } } },
    },
    '/openapi.json': {
      get: {
        tags: ['General'],
        summary: 'Esta especificación',
        description: 'Incluye `x-sin-documentar` con las rutas del Worker que aún no están en la especificación.',
        responses: { '200': json({ type: 'object' }), ...SIN_SESION },
      },
    },
    '/me': {
      get: {
        tags: ['General'],
        summary: 'Usuario actual',
        responses: { '200': json(ref('Usuario')), '401': err('No autenticado.') },
      },
    },
    '/municipios': {
      get: {
        tags: ['General'],
        summary: 'Municipios del usuario',
        description: 'ADMIN ve todos; el resto, solo sus municipios permitidos (`usuario_municipio`).',
        responses: { '200': json({ type: 'array', items: ref('Municipio') }), ...SIN_SESION },
      },
    },
    '/procesos': {
      get: {
        tags: ['General'],
        summary: 'Procesos electorales con sus elecciones',
        description: 'El más reciente primero.',
        responses: { '200': json({ type: 'array', items: ref('Proceso') }), ...SIN_SESION },
      },
    },
    '/partidos': {
      get: {
        tags: ['General'],
        summary: 'Catálogo de partidos',
        description: 'Ordenado por siglas.',
        responses: { '200': json({ type: 'array', items: ref('Partido') }), ...SIN_SESION },
      },
    },
    '/configuracion': {
      get: {
        tags: ['Configuración'],
        summary: 'Ajustes globales',
        description: 'Sin sesión solo devuelve `tema`; con sesión, todas las claves (p. ej. `partido_propio`).',
        security: [],
        responses: { '200': json({ type: 'object', additionalProperties: { type: 'string' }, examples: [{ tema: 'verde' }] }) },
      },
      patch: {
        tags: ['Configuración'],
        summary: 'Cambiar los ajustes de Prioridad',
        description: 'Solo ADMIN. Cambia solo los campos presentes. Responde todas las claves.',
        requestBody: cuerpo({
          type: 'object',
          properties: {
            partido_propio: nullable('string', { description: 'Siglas de un partido del catálogo, o null para quitarlo.', examples: ['MORENA'] }),
            efectividad: { type: 'integer', minimum: 1, maximum: 100, description: '% de las personas comprometidas que se espera que voten por el partido. Por omisión 50.' },
          },
          minProperties: 1,
        }),
        responses: {
          '200': json({ type: 'object', additionalProperties: { type: 'string' } }),
          '400': err('Partido fuera del catálogo, efectividad inválida o cuerpo vacío.'),
          ...SOLO_ADMIN,
        },
      },
    },
    '/configuracion/tema': {
      put: {
        tags: ['Configuración'],
        summary: 'Cambiar el tema del sitio',
        description: 'Solo ADMIN.',
        requestBody: cuerpo({ type: 'object', properties: { tema: ref('Tema') }, required: ['tema'] }),
        responses: { '200': json({ type: 'object', properties: { tema: ref('Tema') } }), '400': err('Tema inválido.'), '401': err('No autenticado.'), '403': err('No es ADMIN.') },
      },
    },
    '/municipios/{mid}/prioridad': {
      get: {
        tags: ['Prioridad'],
        summary: 'Prioridad por sección',
        description:
          'La estructura (meta de personas para la siguiente elección × efectividad) contra los votos para ganar (votos del ganador de la elección registrada + 1). ' +
          'Clasifica cada sección por la banda de su margen y por si la estructura cubre esos votos. Ordenada por prioridad y, dentro de cada categoría, por la cobertura más baja.',
        parameters: [
          MID,
          query('proceso', 'Por omisión, el más reciente.', { type: 'integer' }),
          query('eleccion', 'Elección del proceso; por omisión Ayuntamiento o la primera con resultados en el municipio.', { type: 'integer' }),
          query('margen', 'Puntos que separan competida de ganada/perdida.', {
            type: 'number',
            exclusiveMinimum: 0,
            maximum: 99,
            default: 10,
          }),
          query('efectividad', '% de las personas comprometidas que se espera que voten por el partido; por omisión, el de Configuración (50).', {
            type: 'number',
            exclusiveMinimum: 0,
            maximum: 100,
          }),
          query('categoria', 'Solo las secciones de esta categoría.', ref('CategoriaPrioridad')),
          ...PAGINA,
        ],
        responses: {
          '200': json(ref('Prioridad')),
          '400': err('Umbral o categoría inválidos.'),
          '404': err('La elección no tiene resultados en el municipio y proceso.'),
          ...LECTURA_MUNICIPIO,
        },
      },
    },
    '/municipios/{mid}/secciones': {
      get: {
        tags: ['Secciones'],
        summary: 'Secciones del municipio con su cobertura',
        parameters: [
          MID,
          query('q', 'Prefijo del número de sección.'),
          query(
            'filtro',
            '`sin-operador`: sin equipo (sin coordinador de sección asignado). `huecos`: con al menos una colonia sin operador. `baja-cobertura`: con operador, pero las personas movilizadas son menos del `umbral` % de la lista nominal.',
            { type: 'string', enum: ['sin-operador', 'huecos', 'baja-cobertura'] },
          ),
          query('umbral', 'Porcentaje de la lista nominal para `filtro=baja-cobertura`.', { type: 'number', exclusiveMinimum: 0, maximum: 100, default: 3 }),
          query('proceso', 'Proceso para casillas y lista nominal; por omisión, el más reciente.', { type: 'integer' }),
          ...PAGINA,
        ],
        responses: {
          '200': json({ type: 'object', properties: { total: int, filas: { type: 'array', items: ref('SeccionFila') } } }),
          '400': err('Umbral inválido.'),
          ...LECTURA_MUNICIPIO,
        },
      },
      post: {
        tags: ['Secciones'],
        summary: 'Alta de sección',
        parameters: [MID],
        requestBody: cuerpo({
          type: 'object',
          properties: { numero: { type: 'integer', minimum: 1, maximum: 9999 }, tipo: ref('TipoSeccion'), sector: nullable('string') },
          required: ['numero'],
        }),
        responses: { '201': json({ type: 'object', properties: { id: int, numero: int } }, 'Creada'), ...ESCRITURA, '409': err('La sección ya existe en el municipio.') },
      },
    },
    '/municipios/{mid}/panel': {
      get: {
        tags: ['Panel'],
        summary: 'Indicadores y resultados del municipio',
        description: 'KPI de cobertura y la votación total de cada elección del proceso.',
        parameters: [MID, query('proceso', 'Por omisión, el más reciente.', { type: 'integer' })],
        responses: { '200': json(ref('Panel')), ...LECTURA_MUNICIPIO },
      },
    },
    '/municipios/{mid}/actividad': {
      get: {
        tags: ['Panel'],
        summary: 'Actividad reciente',
        description: 'Altas y bajas de asignaciones e importaciones del municipio, la más reciente primero.',
        parameters: [MID, query('limite', 'Eventos a devolver.', { type: 'integer', minimum: 1, maximum: 50, default: 10 })],
        responses: { '200': json({ type: 'array', items: ref('EventoActividad') }), ...LECTURA_MUNICIPIO },
      },
    },
    '/municipios/{mid}/secciones/{numero}': {
      get: {
        tags: ['Secciones'],
        summary: 'Detalle de sección por número',
        description: 'Incluye casillas, lista nominal y resultados por elección del proceso.',
        parameters: [MID, path('numero', 'Número de sección (único dentro del municipio).'), query('proceso', 'Por omisión, el más reciente.', { type: 'integer' })],
        responses: { '200': json(ref('SeccionDetalle')), '404': err('La sección no existe en el municipio.'), ...LECTURA_MUNICIPIO },
      },
    },
    '/secciones/{id}': {
      patch: {
        tags: ['Secciones'],
        summary: 'Editar tipo y sector',
        description: 'Solo cambia los campos presentes en el cuerpo.',
        parameters: [SID],
        requestBody: cuerpo({ type: 'object', properties: { tipo: ref('TipoSeccion'), sector: nullable('string') } }),
        responses: { '200': json(Ok), ...ESCRITURA, '404': err('La sección no existe.') },
      },
    },
    '/secciones/{id}/colonias': {
      get: {
        tags: ['Secciones'],
        summary: 'Colonias de la sección con su estructura',
        description: 'Operadores, personas movilizadas y enlaces por colonia. Primero las cubiertas.',
        parameters: [SID],
        responses: { '200': json({ type: 'array', items: ref('ColoniaDeSeccion') }), '404': err('La sección no existe.'), ...LECTURA_MUNICIPIO },
      },
    },
    '/secciones/{id}/historial': {
      get: {
        tags: ['Secciones'],
        summary: 'Historial de la sección',
        description: 'Últimas 30 altas y bajas de asignaciones.',
        parameters: [SID],
        responses: { '200': json({ type: 'array', items: ref('EventoHistorial') }), '404': err('La sección no existe.'), ...LECTURA_MUNICIPIO },
      },
    },
    '/secciones/{id}/colonias/{cid}': {
      put: {
        tags: ['Colonias'],
        summary: 'Agregar colonia a la sección',
        description: 'Idempotente. La colonia debe ser del mismo municipio.',
        parameters: [SID, path('cid', 'Id de la colonia.')],
        responses: { '200': json(Ok), ...ESCRITURA, '404': err('La sección o la colonia no existen.') },
      },
      delete: {
        tags: ['Colonias'],
        summary: 'Quitar colonia de la sección',
        description: 'No se permite si la colonia tiene asignaciones en la sección, aunque estén dadas de baja.',
        parameters: [SID, path('cid', 'Id de la colonia.')],
        responses: { '200': json(Ok), ...ESCRITURA, '404': err('La sección no existe.'), '409': err('La colonia tiene asignaciones en la sección.') },
      },
    },
    '/municipios/{mid}/colonias': {
      get: {
        tags: ['Colonias'],
        summary: 'Colonias del municipio',
        parameters: [
          MID,
          query('q', 'Parte del nombre, CP exacto o número de sección.'),
          query('filtro', 'Solo colonias sin operador.', { type: 'string', enum: ['sin-operador'] }),
          ...PAGINA,
        ],
        responses: {
          '200': json({ type: 'object', properties: { total: int, filas: { type: 'array', items: ref('ColoniaFila') } } }),
          ...LECTURA_MUNICIPIO,
        },
      },
      post: {
        tags: ['Colonias'],
        summary: 'Alta de colonia',
        parameters: [MID],
        requestBody: cuerpo({
          allOf: [
            ref('ColoniaEntrada'),
            { type: 'object', required: ['nombre'], properties: { secciones: { type: 'array', items: int, description: 'Números de sección del municipio.' } } },
          ],
        }),
        responses: { '201': json({ type: 'object', properties: { id: int } }, 'Creada'), ...ESCRITURA, '409': err('Ya existe una colonia con ese nombre y CP.') },
      },
    },
    '/colonias/{id}': {
      patch: {
        tags: ['Colonias'],
        summary: 'Editar colonia',
        description: 'Solo cambia los campos presentes en el cuerpo.',
        parameters: [path('id', 'Id de la colonia.')],
        requestBody: cuerpo(ref('ColoniaEntrada')),
        responses: { '200': json(Ok), ...ESCRITURA, '404': err('La colonia no existe.'), '409': err('Ya existe una colonia con ese nombre y CP.') },
      },
    },
    '/municipios/{mid}/operadores': {
      get: {
        tags: ['Estructura'],
        summary: 'Operadores del municipio',
        description: 'Personas activas con asignaciones vigentes o con enlaces, ordenadas por nombre.',
        parameters: [MID, ...FILTROS_PERSONA, query('enlace', 'Solo operadores con este enlace (id).', { type: 'integer' }), ...PAGINA],
        responses: {
          '200': json({ type: 'object', properties: { total: int, filas: { type: 'array', items: ref('OperadorFila') } } }),
          ...LECTURA_MUNICIPIO,
        },
      },
    },
    '/municipios/{mid}/enlaces': {
      get: {
        tags: ['Estructura'],
        summary: 'Enlaces del municipio (vista por enlace)',
        description: 'Personas que son enlace de al menos un operador activo, con sus totales. No se pagina. Con `seccion` solo cuentan las asignaciones de esa sección.',
        parameters: [MID, ...FILTROS_PERSONA],
        responses: { '200': json({ type: 'array', items: ref('EnlaceFila') }), ...LECTURA_MUNICIPIO },
      },
    },
    '/municipios/{mid}/asignaciones': {
      get: {
        tags: ['Estructura'],
        summary: 'Asignaciones del municipio',
        description:
          'Tabla plana de asignaciones con los totales de lo filtrado. `vigentes`: ni la asignación ni el operador están dados de baja (orden: sección, colonia, operador). ' +
          '`bajas`: asignaciones dadas de baja, la más reciente primero. `sin-operador`: pares sección + colonia sin asignación vigente (`filas` son `ColoniaSinOperador`; `q` busca solo en la colonia y se ignora `enlace`). ' +
          'Con `formato=csv` devuelve todo lo filtrado (máximo 20,000 filas) como CSV UTF-8 con BOM para Excel.',
        parameters: [
          MID,
          query('estado', 'Qué filas devolver.', { type: 'string', enum: ['vigentes', 'bajas', 'sin-operador'], default: 'vigentes' }),
          query('q', 'Parte del nombre del operador o de la colonia.'),
          query('seccion', 'Número de sección.', { type: 'integer' }),
          query('enlace', 'Solo operadores con este enlace (id).', { type: 'integer' }),
          query('formato', '`csv` para exportar a Excel (sin paginar).', { type: 'string', enum: ['csv'] }),
          ...PAGINA,
        ],
        responses: {
          '200': {
            description: 'OK',
            content: {
              'application/json': {
                schema: {
                  type: 'object',
                  properties: {
                    total: { ...int, description: 'Filas que cumplen los filtros.' },
                    operadores: { ...int, description: 'Operadores distintos en lo filtrado (0 con `sin-operador`).' },
                    personas: { ...int, description: 'Personas movilizadas en lo filtrado (0 con `sin-operador`).' },
                    filas: { type: 'array', items: { oneOf: [ref('AsignacionFila'), ref('ColoniaSinOperador')] } },
                  },
                },
              },
              'text/csv': { schema: { type: 'string' } },
            },
          },
          '400': err('Parámetros inválidos.'),
          ...LECTURA_MUNICIPIO,
        },
      },
    },
    '/municipios/{mid}/personas/sin-asignar': {
      get: {
        tags: ['Estructura'],
        summary: 'Personas sin asignar',
        description: 'Personas activas sin asignaciones vigentes, sin enlaces propios y que no son enlace de ningún operador activo. La más reciente primero.',
        parameters: [MID, query('q', 'Parte del nombre o del teléfono (desde 3 dígitos).'), ...PAGINA],
        responses: {
          '200': json({ type: 'object', properties: { total: int, filas: { type: 'array', items: ref('PersonaSinAsignar') } } }),
          ...LECTURA_MUNICIPIO,
        },
      },
    },
    '/municipios/{mid}/personas': {
      get: {
        tags: ['Estructura'],
        summary: 'Buscar en el padrón',
        description: 'Personas activas del municipio (para elegir enlaces). Máximo 20.',
        parameters: [MID, query('q', 'Parte del nombre o del teléfono.')],
        responses: { '200': json({ type: 'array', items: ref('PersonaBreve') }), ...LECTURA_MUNICIPIO },
      },
      post: {
        tags: ['Estructura'],
        summary: 'Alta de persona u operador',
        description: 'Sin `enlaces` la persona queda en el padrón sin rol (aparece en Personas sin asignar); con `enlaces` queda como operador con sus 1 o 2 enlaces.',
        parameters: [MID],
        requestBody: cuerpo({ allOf: [ref('PersonaEntrada'), { type: 'object', required: ['nombre'], properties: { enlaces: ref('Enlaces') } }] }),
        responses: { '201': json({ type: 'object', properties: { id: int } }, 'Creada'), ...ESCRITURA, '409': err('El teléfono ya está registrado.') },
      },
    },
    '/personas/{id}': {
      get: {
        tags: ['Estructura'],
        summary: 'Detalle de persona',
        description: 'Enlaces, asignaciones vigentes y operadores de los que es enlace.',
        parameters: [PID],
        responses: { '200': json(ref('PersonaDetalle')), '404': err('La persona no existe.'), ...LECTURA_MUNICIPIO },
      },
      patch: {
        tags: ['Estructura'],
        summary: 'Editar nombre y teléfono',
        description: 'Solo cambia los campos presentes en el cuerpo.',
        parameters: [PID],
        requestBody: cuerpo(ref('PersonaEntrada')),
        responses: { '200': json(Ok), ...ESCRITURA, '404': err('La persona no existe.'), '409': err('Dada de baja o teléfono ya registrado.') },
      },
      delete: {
        tags: ['Estructura'],
        summary: 'Dar de baja',
        description: 'Baja lógica (`deleted_at`) de la persona y de sus asignaciones vigentes. No se permite si es enlace de operadores activos.',
        parameters: [PID],
        responses: {
          '200': json({ type: 'object', properties: { ok: { type: 'boolean' }, asignaciones: { ...int, description: 'Asignaciones dadas de baja.' } } }),
          ...ESCRITURA,
          '404': err('La persona no existe.'),
          '409': err('Ya está dada de baja o es enlace de operadores activos.'),
        },
      },
    },
    '/personas/{id}/enlaces': {
      put: {
        tags: ['Estructura'],
        summary: 'Cambiar los enlaces del operador',
        description: 'Reemplaza los enlaces; aplican a todas las asignaciones del operador.',
        parameters: [PID],
        requestBody: cuerpo({ type: 'object', required: ['enlaces'], properties: { enlaces: ref('Enlaces') } }),
        responses: { '200': json(Ok), ...ESCRITURA, '404': err('La persona no existe.'), '409': err('La persona está dada de baja.') },
      },
    },
    '/personas/{id}/asignaciones': {
      post: {
        tags: ['Estructura'],
        summary: 'Asignar el operador a una colonia',
        description: 'La colonia debe pertenecer a la sección y la sección al municipio del operador.',
        parameters: [PID],
        requestBody: cuerpo({
          type: 'object',
          required: ['seccion_id', 'colonia_id'],
          properties: { seccion_id: int, colonia_id: int, num_personas: { type: 'integer', minimum: 0, default: 0 }, observaciones: nullable('string') },
        }),
        responses: {
          '201': json({ type: 'object', properties: { id: int } }, 'Creada'),
          ...ESCRITURA,
          '404': err('La persona no existe.'),
          '409': err('Ya está asignado a esa colonia en esa sección, o la persona está dada de baja.'),
        },
      },
    },
    '/movil/municipios/{mid}/catalogo': {
      get: {
        tags: ['Captura móvil'],
        summary: 'Catálogos del municipio para capturar',
        description: 'Secciones, colonias (con sus números de sección) y casillas del proceso más reciente. La app los guarda para capturar sin conexión.',
        parameters: [MID],
        responses: { '200': json(ref('CatalogoMovil')), ...LECTURA_MUNICIPIO, '404': err('El municipio no existe.') },
      },
    },
    '/movil/ciudadanos': {
      get: {
        tags: ['Captura móvil'],
        summary: 'Mis registros',
        description:
          'Solo los registros del propio usuario, sea cual sea su rol: cuántos lleva (`total`, `hoy` y `semana`, con hora de México UTC-6; la semana empieza el lunes) ' +
          'y la lista de personas que registró, la más reciente primero.',
        parameters: PAGINA,
        responses: {
          '200': json({
            type: 'object',
            properties: {
              total: int,
              hoy: int,
              semana: int,
              pagina: int,
              filas: {
                type: 'array',
                items: { type: 'object', properties: { uuid: { type: 'string', format: 'uuid' }, nombre: { type: 'string' }, seccion: nullable('integer'), created_at: { type: 'string', format: 'date-time' } } },
              },
            },
          }),
          '401': err('No autenticado.'),
          '403': err('Rol CONSULTA.'),
        },
      },
      post: {
        tags: ['Captura móvil'],
        summary: 'Registrar un ciudadano',
        description:
          'Idempotente por `uuid`: si el celular reintenta, responde 200 con `ya_existia: true` y el mismo `id`. ' +
          'Si la CURP o la clave de elector ya están registradas responde 409 sin decir quién lo capturó; el intento queda guardado para el coordinador general (`GET /municipios/{mid}/duplicados`). ' +
          'La colonia y la casilla deben ser del municipio. Después se suben las fotos y la firma con `PUT /movil/ciudadanos/{uuid}/archivos/{tipo}`.',
        requestBody: cuerpo(ref('CiudadanoEntrada')),
        responses: {
          '200': json({ type: 'object', properties: { id: int, uuid: { type: 'string' }, ya_existia: { type: 'boolean', const: true } } }, 'Ya estaba registrado con ese uuid.'),
          '201': json({ type: 'object', properties: { id: int, uuid: { type: 'string' } } }, 'Creado'),
          '400': err('Datos inválidos, colonia o casilla de otro municipio.'),
          '401': err('No autenticado.'),
          '403': err('Rol CONSULTA o sin acceso al municipio.'),
          '409': json(
            { type: 'object', properties: { error: { type: 'string' } } },
            'La persona ya está registrada (o el uuid es de otro usuario).',
          ),
        },
      },
    },
    '/movil/ciudadanos/{uuid}/archivos/{tipo}': {
      put: {
        tags: ['Captura móvil'],
        summary: 'Subir o reemplazar una foto o la firma',
        description:
          'El cuerpo es la imagen tal cual (`image/jpeg`, `image/png` o `image/webp`, máximo 6 MB); se comprueba que el contenido corresponda al `Content-Type`. ' +
          'Se guarda en R2 como `ciudadanos/<CURP>/<tipo>.<ext>` (`ciudadanos/sin-curp/<id>/...` si el registro no tiene CURP). Solo quien capturó el registro, o un ADMIN. Repetir la petición reemplaza el archivo.',
        parameters: [path('uuid', 'Uuid del registro.', { type: 'string', format: 'uuid' }), path('tipo', 'Qué archivo es.', ref('TipoArchivo'))],
        requestBody: {
          required: true,
          content: { 'image/jpeg': { schema: { type: 'string', format: 'binary' } }, 'image/png': { schema: { type: 'string', format: 'binary' } }, 'image/webp': { schema: { type: 'string', format: 'binary' } } },
        },
        responses: {
          '200': json({ type: 'object', properties: { ok: { type: 'boolean', const: true }, bytes: int } }),
          '400': err('uuid o tipo inválidos, Content-Type no admitido, archivo vacío, de más de 6 MB o que no es una imagen.'),
          '401': err('No autenticado.'),
          '403': err('Rol CONSULTA, o el registro lo capturó otro usuario.'),
          '404': err('El registro no existe.'),
        },
      },
    },
    '/municipios/{mid}/ciudadanos': {
      get: {
        tags: ['Ciudadanos'],
        summary: 'Padrón de ciudadanos del municipio',
        description: 'Solo ADMIN y CAPTURISTA con acceso al municipio. Más reciente primero.',
        parameters: [
          MID,
          query('q', 'Parte del nombre, del teléfono, o inicio de la CURP o de la clave de elector.'),
          query('estatus', 'Un estatus.', ref('Estatus')),
          query('capturista', 'Id del usuario que capturó.', { type: 'integer' }),
          query('seccion', 'Número de sección de la INE.', { type: 'integer' }),
          ...PAGINA,
        ],
        responses: {
          '200': json({ type: 'object', properties: { total: int, pagina: int, filas: { type: 'array', items: ref('CiudadanoFila') } } }),
          '400': err('Filtro inválido.'),
          '401': err('No autenticado.'),
          '403': err('Rol CONSULTA o LIDER, o sin acceso al municipio.'),
        },
      },
    },
    '/municipios/{mid}/duplicados': {
      get: {
        tags: ['Ciudadanos'],
        summary: 'Intentos de registrar a un promovido repetido',
        description: 'Solo ADMIN. Cada intento trae quién lo hizo y el registro original con quién lo capturó. Más reciente primero.',
        parameters: [
          MID,
          query('q', 'Parte del nombre, o inicio de la CURP o de la clave de elector.'),
          query('intentado_por', 'Id del usuario que hizo el intento.', { type: 'integer' }),
          ...PAGINA,
        ],
        responses: {
          '200': json({
            type: 'object',
            properties: {
              total: int,
              pagina: int,
              filas: {
                type: 'array',
                items: {
                  type: 'object',
                  properties: {
                    id: int,
                    nombre: { type: 'string' },
                    curp: nullable('string'),
                    clave_elector: nullable('string'),
                    telefono: nullable('string'),
                    seccion: nullable('integer'),
                    created_at: { type: 'string', format: 'date-time' },
                    intentado_por: int,
                    intento_nombre: { type: 'string' },
                    original_id: int,
                    original_nombre: { type: 'string' },
                    original_fecha: { type: 'string', format: 'date-time' },
                    original_capturista: { type: 'string' },
                    veces: { type: 'integer', description: 'Intentos totales contra ese mismo registro.' },
                  },
                },
              },
            },
          }),
          '401': err('No autenticado.'),
          '403': err('No es ADMIN, o sin acceso al municipio.'),
        },
      },
    },
    '/ciudadanos/{id}/archivos/{tipo}': {
      get: {
        tags: ['Ciudadanos'],
        summary: 'Descargar una foto o la firma',
        description: 'Devuelve la imagen (no JSON). Solo ADMIN y CAPTURISTA con acceso al municipio del registro.',
        parameters: [path('id', 'Id del ciudadano.'), path('tipo', 'Qué archivo es.', ref('TipoArchivo'))],
        responses: {
          '200': { description: 'La imagen.', content: { 'image/jpeg': { schema: { type: 'string', format: 'binary' } }, 'image/png': { schema: { type: 'string', format: 'binary' } }, 'image/webp': { schema: { type: 'string', format: 'binary' } } } },
          '400': err('Tipo inválido.'),
          '401': err('No autenticado.'),
          '403': err('Rol sin permiso o sin acceso al municipio.'),
          '404': err('El registro no existe o no tiene ese archivo.'),
        },
      },
    },
    '/usuarios': {
      get: {
        tags: ['Usuarios'],
        summary: 'Usuarios',
        description: 'Sin paginar. Los activos primero, por nombre.',
        parameters: [query('q', 'Parte del nombre o del email.'), query('estado', 'Solo activos o inactivos.', { type: 'string', enum: ['activos', 'inactivos'] })],
        responses: { '200': json({ type: 'array', items: ref('UsuarioFila') }), '400': err('estado inválido.'), ...SOLO_ADMIN },
      },
      post: {
        tags: ['Usuarios'],
        summary: 'Dar de alta un usuario',
        description: 'Alta por email; entra con Google y en su primer login se guarda su `google_sub`.',
        requestBody: cuerpo({ allOf: [ref('UsuarioEntrada'), { required: ['email', 'nombre', 'rol'] }] }),
        responses: {
          '201': json({ type: 'object', properties: { id: int } }, 'Creado'),
          '400': err('Datos inválidos, municipio inexistente o sin municipios (rol distinto de ADMIN).'),
          ...SOLO_ADMIN,
          '409': err('Ya hay un usuario con ese email.'),
        },
      },
    },
    '/municipios/{mid}/integrantes': {
      get: {
        tags: ['Equipo'],
        summary: 'Equipo de promoción del municipio',
        description:
          'Coordinadores de sección, líderes territoriales y promotores activos, sin paginar; el cliente arma el árbol con `superior_id` (null = depende directo del coordinador general). ' +
          '`capturados` son los promovidos que registró con su usuario de la app; `telefonos` los teléfonos activos y `codigos` los códigos de invitación sin canjear.',
        parameters: [MID],
        responses: {
          '200': json({ type: 'array', items: ref('Integrante') }),
          ...SOLO_ADMIN,
        },
      },
      post: {
        tags: ['Equipo'],
        summary: 'Dar de alta a una persona del equipo',
        description:
          'Solo el ADMIN (coordinador general). Jerarquía: un coordinador de sección no lleva `superior_id`; un líder territorial depende de un coordinador de sección; un promotor depende de un líder o de un coordinador de sección. ' +
          'Con `acceso: true` crea también su usuario de la app (rol LIDER); el código de invitación se genera después con `POST /usuarios/{id}/dispositivos`.',
        parameters: [MID],
        requestBody: cuerpo({
          type: 'object',
          required: ['nivel', 'nombre', 'telefono'],
          properties: {
            nivel: { type: 'string', enum: ['COORDINADOR_SECCION', 'LIDER_TERRITORIAL', 'PROMOTOR'] },
            nombre: { type: 'string' },
            telefono: { type: 'string', description: '10 dígitos (se aceptan espacios, guiones y paréntesis).' },
            superior_id: { ...nullable('integer'), description: 'Id de quien es su superior; obligatorio salvo para un coordinador de sección.' },
            acceso: { type: 'boolean', description: 'Crear su usuario de la app.' },
            secciones: { type: 'array', items: { type: 'integer' }, description: 'Números de sección que operará; una o más, obligatorio para un coordinador de sección y no se admite en los demás niveles.' },
          },
        }),
        responses: {
          '201': json(ref('Integrante'), 'Persona creada (sin conteos).'),
          '400': err('Datos inválidos, nivel o superior no permitido, o secciones faltantes o inexistentes.'),
          ...SOLO_ADMIN,
          '404': err('El municipio no existe.'),
          '409': err('Ya hay alguien con ese teléfono en el equipo, o una sección ya tiene coordinador.'),
        },
      },
    },
    '/municipios/{mid}/integrantes/secciones': {
      get: {
        tags: ['Equipo'],
        summary: 'Secciones del municipio con su coordinador',
        description: 'Todas las secciones por número, con los coordinadores de sección que la operan (`coordinadores`, vacío si no tiene; una sección puede tener varios). Alimenta el selector de secciones.',
        parameters: [MID],
        responses: {
          '200': json({
            type: 'array',
            items: { type: 'object', properties: { id: int, numero: int, coordinadores: { type: 'array', items: { type: 'object', properties: { id: int, nombre: { type: 'string' } } } } } },
          }),
          ...SOLO_ADMIN,
        },
      },
    },
    '/integrantes/{id}': {
      patch: {
        tags: ['Equipo'],
        summary: 'Editar a una persona del equipo',
        description: 'Cambia `nombre`, `telefono` o `superior_id` (campos presentes). `acceso: true` crea su usuario de la app si aún no lo tiene. El nivel no se cambia.',
        parameters: [path('id', 'Id de la persona del equipo.')],
        requestBody: cuerpo({
          type: 'object',
          properties: { nombre: { type: 'string' }, telefono: { type: 'string' }, superior_id: nullable('integer'), acceso: { type: 'boolean' }, secciones: { type: 'array', items: { type: 'integer' }, description: 'Reemplaza las secciones del coordinador de sección (al menos una).' } },
        }),
        responses: {
          '200': json(ref('Integrante')),
          '400': err('Datos inválidos, superior no permitido o secciones inexistentes.'),
          ...SOLO_ADMIN,
          '404': err('La persona no existe.'),
          '409': err('Ya hay alguien con ese teléfono en el equipo, o una sección ya tiene otro coordinador.'),
        },
      },
      delete: {
        tags: ['Equipo'],
        summary: 'Dar de baja a una persona del equipo',
        description: 'Baja lógica. Corta su acceso a la app (usuario inactivo y teléfonos revocados); sus registros de promovidos se conservan. No se puede si tiene personas debajo.',
        parameters: [path('id', 'Id de la persona del equipo.')],
        responses: { '200': json(Ok), ...SOLO_ADMIN, '404': err('La persona no existe.'), '409': err('Tiene personas debajo.') },
      },
    },
    '/usuarios/{id}/dispositivos': {
      get: {
        tags: ['Usuarios'],
        summary: 'Teléfonos de un líder',
        description: 'Códigos de invitación y teléfonos del usuario, el más reciente primero. `estado`: `pendiente` (código sin canjear), `activo`, `revocado` o `vencido`.',
        parameters: [UID],
        responses: {
          '200': json({
            type: 'array',
            items: {
              type: 'object',
              properties: {
                id: int,
                nombre: nullable('string'),
                estado: { type: 'string', enum: ['pendiente', 'activo', 'revocado', 'vencido'] },
                creado_at: { type: 'string', format: 'date-time' },
                expira_at: { ...nullable('string'), description: 'Vencimiento del código; null si ya se canjeó.' },
                activado_at: nullable('string'),
                ultimo_uso_at: nullable('string'),
                revocado_at: nullable('string'),
              },
            },
          }),
          ...SOLO_ADMIN,
        },
      },
      post: {
        tags: ['Usuarios'],
        summary: 'Generar un código de invitación',
        description:
          'Crea un código de 8 caracteres (`XXXX-XXXX`) de un solo uso. Su vigencia se da en días con `dias` (0 u omitido = sin vigencia, no vence). Se devuelve **una sola vez**: el servidor guarda solo su hash. ' +
          'Solo para usuarios activos con rol LIDER.',
        parameters: [UID],
        requestBody: {
          required: false,
          content: {
            'application/json': {
              schema: { type: 'object', properties: { dias: { type: 'integer', minimum: 0, maximum: 365, default: 0, description: 'Vigencia en días; 0 = sin vigencia.' } } },
            },
          },
        },
        responses: {
          '201': json(
            { type: 'object', properties: { id: int, codigo: { type: 'string', example: 'HDBY-WM7T' }, expira_at: { ...nullable('string'), description: 'Vencimiento; null si no tiene vigencia.' } } },
            'Código creado.',
          ),
          '400': err('El usuario no es LIDER o está inactivo, o `dias` no es un entero de 0 a 365.'),
          ...SOLO_ADMIN,
          '404': err('El usuario no existe.'),
        },
      },
    },
    '/dispositivos/{id}': {
      delete: {
        tags: ['Usuarios'],
        summary: 'Revocar un teléfono o anular un código',
        description: 'El teléfono pierde el acceso en su siguiente petición (responde 401 y la app vuelve a pedir un código).',
        parameters: [path('id', 'Id del dispositivo.')],
        responses: { '200': json(Ok), ...SOLO_ADMIN, '404': err('No existe o ya estaba revocado.') },
      },
    },
    '/movil/activar': {
      post: {
        tags: ['Captura móvil'],
        summary: 'Activar la app con un código de invitación',
        description:
          'Pública (la app todavía no tiene token). Canjea un código vigente por un token de 90 días ligado a este teléfono. El código solo sirve una vez; ' +
          'si es inválido, ya se usó, venció o se anuló responde 400 con el mismo mensaje.',
        security: [],
        requestBody: cuerpo({
          type: 'object',
          required: ['codigo'],
          properties: { codigo: { type: 'string', example: 'HDBY-WM7T', description: 'Con o sin guion, mayúsculas o minúsculas.' }, nombre: { type: 'string', description: 'Modelo del teléfono (opcional).' } },
        }),
        responses: {
          '200': json({
            type: 'object',
            properties: {
              token: { type: 'string', description: 'JWT para `Authorization: Bearer`.' },
              expira_at: { type: 'string', format: 'date-time' },
              usuario: { type: 'object', properties: { id: int, nombre: { type: 'string' }, email: { type: 'string' } } },
            },
          }),
          '400': err('Código no válido o vencido.'),
        },
      },
    },
    '/usuarios/{id}': {
      patch: {
        tags: ['Usuarios'],
        summary: 'Editar un usuario',
        description:
          'Solo cambia los campos presentes; `municipios` reemplaza la lista. El email solo se cambia mientras el usuario no haya entrado. ' +
          'El ADMIN no puede cambiar su propio rol ni desactivarse, y siempre debe quedar un ADMIN activo. Un usuario inactivo no entra y su sesión deja de funcionar.',
        parameters: [UID],
        requestBody: cuerpo({ allOf: [ref('UsuarioEntrada'), { type: 'object', properties: { activo: { type: 'boolean' } } }] }),
        responses: {
          '200': json(Ok),
          '400': err('Datos inválidos, municipio inexistente o sin municipios.'),
          ...SOLO_ADMIN,
          '404': err('El usuario no existe.'),
          '409': err('Email repetido o ya vinculado, cambio de rol o desactivación propia, o se quedaría sin ADMIN activo.'),
        },
      },
    },
    '/asignaciones/{id}': {
      patch: {
        tags: ['Estructura'],
        summary: 'Editar personas y observaciones',
        parameters: [AID],
        requestBody: cuerpo({ type: 'object', properties: { num_personas: { type: 'integer', minimum: 0 }, observaciones: nullable('string') } }),
        responses: { '200': json(Ok), ...ESCRITURA, '404': err('No existe o ya fue dada de baja.') },
      },
      delete: {
        tags: ['Estructura'],
        summary: 'Quitar asignación',
        description: 'Baja lógica; queda en el historial de la sección.',
        parameters: [AID],
        responses: { '200': json(Ok), ...ESCRITURA, '404': err('No existe o ya fue dada de baja.') },
      },
    },
  } as Record<string, Obj>,
}

// operationId derivado de método y ruta (p. ej. getMunicipiosMidSecciones) para los generadores de clientes.
for (const [ruta, ops] of Object.entries(openapi.paths)) {
  for (const [metodo, op] of Object.entries(ops)) {
    const partes = ruta.split(/[/{}.]+/).filter(Boolean).map((x) => x[0].toUpperCase() + x.slice(1))
    ;(op as Obj).operationId ??= metodo + partes.join('')
  }
}

/** Rutas del Worker (`app.routes`) que no están en la especificación, como "GET /municipios/{mid}". */
export function sinDocumentar(rutas: { method: string; path: string }[]): string[] {
  const faltan = new Set<string>()
  for (const r of rutas) {
    if (r.method === 'ALL') continue // middleware
    const p = r.path.replace(/^\/api/, '').replace(/:(\w+)/g, '{$1}')
    const op = openapi.paths[p] as Obj | undefined
    if (!op?.[r.method.toLowerCase()]) faltan.add(`${r.method} ${p}`)
  }
  return [...faltan]
}
