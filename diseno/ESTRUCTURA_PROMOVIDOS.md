# Estructura de promovidos (rediseño en definición)

> **Estado: definido en conversación, todavía NO implementado.** Esta es la copia en el repo de la minuta que se presenta al coordinador general (Claude Docs: https://claude.ai/artifact/PSPK4vGLuG8mcW1ZD3RmEH). Si cambia una decisión, actualizar este archivo y la minuta. No se cambia código ni modelo de datos hasta cerrar las preguntas pendientes y tener el visto bueno de Rosain.

Fecha: 16 de diciembre de 2026. Base: el diagrama de clases de la estructura y las aclaraciones de Rosain. Reglas al redactar la minuta: decir "coordinador general" (no su nombre) y no escribir "se acordó": se escribe cómo quedará.

## Avance

- **Hecho (sitio):** alta de coordinadores de sección, líderes territoriales y promotores por el coordinador general (`/equipo`, migración `0005`), con código de invitación para la app. Sin territorio por ahora. **Publicado en producción el 2026-12-17.** Ver `CLAUDE.md`.
- **Siguiente paso sugerido:** que el coordinador general responda las preguntas pendientes (sobre todo 1 y 2: qué pasa con operadores/enlaces/asignaciones y el territorio de cada nivel); con eso, diseñar el promovido con "depende de" y jefe de familia (migración, API, formulario de la app) y el intento de duplicado.
- **Falta:** promovido con "depende de" y jefe de familia, intento de duplicado guardado, fotos opcionales en la app, mapa de calor, y qué se hace con operadores/enlaces/asignaciones.

## Estructura

Pirámide donde cada persona responde a un solo superior. Solo Cacahoatán, un candidato por municipio (el municipio se conserva en el modelo por si el alcance cambia).

| Nivel | Qué es | Captura en la app | Datos que se registran |
|---|---|---|---|
| Candidato | Uno por municipio | No | No se registra como persona; dato del municipio |
| Coordinador general | Único; administra el sitio | No | Nombre y teléfono |
| Coordinador de sección | Responsable de una sección | Sí | Nombre y teléfono |
| Líder territorial | Responsable de un territorio | Sí | Nombre y teléfono |
| Promotor | Promueve a ciudadanos | Sí | Nombre y teléfono |
| Jefe de familia | Es un promovido; puede ser el origen de otros | No | Los de un promovido (INE completa) |
| Promovido | Ciudadano promovido | Es a quien se captura | INE (frente y reverso), contacto y datos políticos |

Un promovido puede depender de **cualquier** nivel superior, incluso saltando niveles.

Idea de modelo (a validar): una tabla de personas con nivel y `superior_id` (autorreferencia) en vez de herencia; los totales se calculan con consultas recursivas, no se guardan. El promovido es el `ciudadano` actual (INE) con "quién lo capturó" (`created_by`, usuario de la app) y "de quién depende" (nodo de la estructura, puede ser el capturista o un jefe de familia) como datos distintos.

## Quién captura y quién ve qué

- Capturan promovidos desde la app: coordinador de sección, líder territorial y promotor. El jefe de familia no captura.
- Solo el coordinador general registra en el sitio a todos los niveles superiores y dice de quién depende cada uno.
- En la app cada persona ve únicamente lo que ella capturó. El coordinador general ve todo en el sitio.
- Puede haber personas de la estructura sin usuario en la app.
- Cada teléfono se autoriza con un código de un solo uso (ya implementado, ver `CLAUDE.md`).

## Reglas de los promovidos

- **Jefe de familia**: un promovido marcado como tal, no se registra aparte; cuenta como promovido y sus familiares quedan ligados a él.
- **Al capturar**: el formulario, junto al aviso de privacidad, permite elegir un jefe de familia si aplica; por omisión depende de quien captura.
- **Un promovido cuenta una sola vez**, aunque venga de dos o más personas (CURP y clave de elector ya son únicas entre registros activos).
- **Segundo intento**: la app solo avisa "ya estaba registrado" y **no muestra quién lo registró antes** (hoy el aviso muestra nombre y fecha: hay que quitarlo). El intento **se guarda** (quién y cuándo), ligado al promovido existente, para saber que lo registraron dos o más personas (hoy el 409 se rechaza sin dejar registro).
- **Resolución de duplicados**: a quién pertenece lo define el coordinador general más adelante, quizá directo en la base; por ahora no hay pantalla.
- **Sin edición**: no hay módulo de edición; el jefe de familia y de quién depende cada promovido se definen al capturar.
- Por ahora nadie cambia de promotor ni de rama.

## Alcance de la app y del sitio

- **Reportes**: mapa de calor por sección; se totalizan los promovidos de cada sección y se marca en verde cuando cuenta con el 80 % de las personas de la sección.
- **Fotos**: además de las dos de la INE, fotos opcionales (ciudadano, domicilio, fachada).
- **Firma**: no se necesita. **GPS**: la app no lo usa.
- **Aviso de privacidad**: el texto oficial se definirá después; mientras tanto se usa el provisional (`Aviso.kt`).

## Descartado

Campo "confirmado" y "título" (errores del diagrama), "Operador político" como nivel, varios candidatos o municipios (Tapachula fuera), que los usuarios de la app vean lo de otros, GPS y firma.

## Preguntas pendientes (para el coordinador general salvo que se indique)

1. **Resuelta (2026-12-17): quedan fuera del sitio** (operadores, enlaces, asignaciones y Prioridad se quitaron). ~~¿Qué pasa con lo anterior: operadores, enlaces, asignaciones por colonia y la meta de la pantalla Prioridad?~~ Hoy cada operador tiene sección, colonia, 1 o 2 enlaces y una meta; opciones: conservarlo, reemplazarlo por la estructura nueva o archivarlo. Los datos actuales son de prueba.
2. ¿Qué territorio tiene cada nivel? **El coordinador de sección tiene una o varias secciones (resuelto 2026-12-17; una sección, un solo coordinador).** falta el del líder territorial y el promotor (colonia, sección o ninguno).
3. Si alguien captura a un promovido cuya sección de la INE no es la suya: ¿se permite, se avisa o se bloquea? Propuesta: permitir y avisar si el territorio no está definido.
4. ¿Se fijan metas de promovidos por promotor, líder o coordinador? ¿A qué nivel? (Prioridad compara una meta contra los votos para ganar una sección.)
5. Mapa de calor: el 80 % ¿se calcula sobre la lista nominal de la sección (propuesta; ya está cargada por casilla) o sobre otra base?
6. Mapa de calor: además del verde (80 % o más), ¿hay colores y rangos para el resto (p. ej. amarillo y rojo)?
7. Mapa de calor: ¿de dónde se toman los límites (polígonos) de las secciones de Cacahoatán? El sistema no los tiene. (Rosain y coordinador general)

## Trabajo previsto cuando se cierre lo anterior

- Modelo de datos y migración de la estructura (personas, nivel, superior, territorio, vínculo promovido → jefe de familia).
- Decidir el destino de operadores, enlaces, asignaciones y Prioridad.
- App: elegir "depende de" y marcar jefe de familia al capturar; guardar el intento de duplicado sin revelar quién registró antes; fotos opcionales.
- Sitio: alta de niveles superiores por el coordinador general, vista de todo el padrón y mapa de calor por sección.
- Sustituir el aviso de privacidad provisional cuando se defina.
