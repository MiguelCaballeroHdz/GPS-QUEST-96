# Spec 021 — Conductor por rumbo GPS sin atasco retenido

Estado: APROBADA por Miguel el 2026-12-18 18:55 CST (visto bueno +
R5 con indicador de rumbo no interactivo) e IMPLEMENTADA en host en
el tramo #35 (revista 20:30 del 2026-12-18): criterios host 1–4
verdes (`BearingDriverHostTest` 51 comprobaciones,
`ControlsPolicyHostTest` 17). Criterios POCO 5–7 pendientes del gate
de calle de Miguel sobre la punta #35; nada probado en PC/POCO.

## Problema verificado en calle (17 dic 2026, POCO de Miguel)

- Caminando en GPS Real, Pasos sube (47→160) y el clima marca Nublado,
  pero el avatar se atasca junto a árboles/NPC y solo se libera cuando
  Miguel cambia el sentido de caminata.
- En auto, Pasos en 0 NO es bug (filtro de velocidad); el joystick se
  vio moverse con el GPS. En mapa GPS Real no debe verse joystick
  interactivo: controles solo en eventos (slice 5 / PR #29).

## Causa raíz en el código de la punta (auditoría 18 dic)

Sin rejilla de colisión pinneada (volcado 005 pendiente) no hay camino
activo, así que el conductor real en calle es el fallback por rumbo,
no el pathfinder de la 019:

1. `MainActivity.syncAvatarToRealGps()` corre 1 vez/s (HUD) y, con
   velocidad > 0,5 m/s, llama `applyJoypadFromBearing(bearing)`.
2. `applyJoypadFromBearing` presiona la cardinal dominante en continuo
   (`setDirBits` retiene el bit hasta el siguiente sync). Contra una
   pared/árbol/NPC del juego, la cardinal queda presionada sin
   liberación, sin reintento y sin paso lateral: el anti-atasco de la
   019 (slice 2) solo vive en `PathFollower`, que sin camino no corre.
3. Sin histéresis en las fronteras de cardinal (45°/135°/225°/315°):
   caminando en diagonal el rumbo GPS oscila y la cardinal puede
   alternar o quedarse en la que bloquea.
4. `derivedBearingDeg` devuelve 180° (DOWN) si el fix no trae rumbo y
   el desplazamiento es ≤ 1 m: dirección inventada, contra M4
   (sin dato no se inventa).
5. Joystick: `ControlsPolicy.joystickVisible` ya lo oculta en GPS Real
   con fix y sin evento; si se vio en auto, o el build no era la punta
   o `emulatorNeedsInput()`/sin-fix lo mantenía visible. No afirmar
   cuál sin confirmar el build probado (pendiente de Miguel).

## Reglas (cuando Miguel apruebe)

- R1. El fallback por rumbo es transitorio hasta la 005; no crece como
  segundo sistema de movimiento. Toda la lógica nueva va en una clase
  pura host-testeable (sin Android), estilo `ControlsPolicy`.
- R2. Histéresis de cardinal: cambiar de cardinal exige cruzar la
  frontera por un margen (propuesta 10°) o sostener el rumbo nuevo
  2 syncs seguidos; un giro real de 90°/180° de Miguel desbloquea en
  ≤ 2 s.
- R3. Anti-atasco del fallback: si la posición ROM no cambia en 3 s
  con cardinal presionada y pasos/velocidad reales, liberar la
  cruceta 300 ms y probar la cardinal perpendicular hacia el rumbo
  real (nunca retroceder contra el sentido de caminata); si también
  bloquea, pausar el conductor hasta que el rumbo cambie ≥ 45°.
  Nunca obligar a Miguel a girar en la calle (Modo Seguro manda).
- R4. Sin rumbo válido no hay cardinal: se libera la cruceta; prohibido
  el 180° por defecto.
- R5. En mapa GPS Real el joystick no se ve ni se mueve con el GPS.
  Indicador de rumbo no interactivo (aprobado por Miguel el
  2026-12-18; la alternativa de joystick simplemente oculto quedó
  descartada): muestra la cardinal retenida por el conductor. En
  eventos (combate/menú/pausa) controles automáticos como ya hace
  el slice 5, y el conductor cede la cruceta mientras el evento
  pide input.
- R6. Con camino activo (post-005) el rumbo sigue sin pisar la cruceta
  y este fallback se retira; la spec 019 no se reabre.

## Criterios de aceptación

Host (antes de dar el slice por cerrado):
1. Test puro: rumbo diagonal oscilando ±5° sobre una frontera no
   alterna la cardinal; giro sostenido de 90° cambia en ≤ 2 syncs.
2. Test puro: 3 s sin cambio de posición ROM con cardinal presionada
   dispara liberación + perpendicular una sola vez por atasco; sin
   pasos/velocidad reales no dispara.
3. Test puro: fix sin rumbo no produce cardinal (cruceta liberada).
4. `ControlsPolicyHostTest` sigue verde: joystick oculto en GPS Real
   con fix y sin evento; visible en evento y en Sofá.

POCO (Miguel, build sobre la punta de código vigente):
5. Caminata GPS Real: el avatar no queda atascado > 3 s junto a
   árboles/NPC; al girar 90°/180° retoma sin tocar la pantalla.
6. En mapa GPS Real no se ve joystick; en combate aparecen controles
   y al terminar se ocultan solos.
7. Hoja de veredicto pasa/falla: fps, underruns (AUD012), canales.

## Fuera de alcance

- Volcado 005, criterios 6/8 de la 019, `map_id` (sigue provisional),
  gate 009 ruta 29, fusión de la fila #14→#35 (decide Miguel).
