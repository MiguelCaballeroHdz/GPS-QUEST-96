# spec.md — 019 Ruta Maestra

Estado: **APROBADA 2026-12-06 22:06 por Miguel** — escrita 2026-11-29,
sesión dom 06:00; revisada 2026-12-06 (sesión dom 06:00) contra la línea
consolidada `004-slice-5` @ `da0e89c`. Los slices 1–4 de la 020 ya están
hechos en host (PRs #8/#9/#11/#12, gates POCO pendientes) y el
prerrequisito de M8/M9 ya existe (`RoadClass`, PR #13, fusionado
2026-12-07 04:15 UTC por Miguel; línea @ `0293a40`). Los slices de
código ya están desbloqueados (misma regla que
`specs/009-b2-spawns/plan.md`).

Origen: decisión de Miguel 2026-11-20 (gate POCO en calle: el GPS inyecta
el D-Pad 1 a 1 y el sprite se pega a las paredes; cambiar el modelo) +
idea de Miguel 2026-11-27 (ruta maestra interna por juego, con nodos;
acercarse físicamente al siguiente nodo = avanzar la historia;
retroceder = volver; checkpoints siempre fijos) + orden por capas del
27 nov (la ruta es la capa 5, después de la emulación, el mapa, los
sprites y los nodos). Sesión dom 29 nov 06:00: reorden completo + esta
spec. Los slices 1–4 de la 020 ya están hechos en host (cierre de la
capa 1, PRs #8/#9/#11/#12): los slices de la 019 van sobre la línea
consolidada `004-slice-5` @ `0293a40` (PR #13 fusionado 2026-12-07;
host verificado 2026-12-07: C++ 347 comprobaciones, Java 768,
0 fallos). Slice 1 hecho en host 2026-12-07 (rama
`019-slice-1-pathfinder`, PR #14).

## 0. Principio rector

**La ruta es la columna de la historia.** El jugador camina su ciudad y
la historia avanza; nada de lo caminado se pierde aunque el emulador se
duerma; el GPS manda avance, nunca dirección. Los datos del juego
disponen, el GPS propone (004 §0): la ruta no inventa eventos, no
reubica puntos y no sobrescribe las probabilidades de encuentro del
motor.

## 1. Objetivo

Unir en una sola columna lo que ya existe — 004 (nodos y progreso),
009 slice 3 (disparo fiel por paso real), 016 (estado del emulador),
017/018 (avatar y mapa ilustrado) — y añadir lo que falta para que la
ruta sea jugable en la calle sin peligro y sin perder avance:

1. Checkpoints fijos guardados a disco al alcanzarlos.
2. La ruta vive fuera del emulador (un sueño o un crash no la borra).
3. El GPS avanza al sprite por el camino del juego, no lo dirige.
4. El sprite no se queda pegado: auto-desatorar + botón Desatorar.
5. Modo Seguro: el juego nunca pide cruzar una calle ni caminar en
   sentido contrario.
6. Contrato de modo mapa/emulador blindado: el modo manual no cambia solo.

## 2. Decisiones

| # | Decisión | Consecuencia en esta spec |
|---|---|---|
| D1 | **La ruta vive fuera del emulador** | El estado de la ruta (`RouteProgress`, `RouteBundle`) es Java + JSON en `filesDir/routes/`. El núcleo solo expone posición y estado por los puentes de solo lectura que ya existen. Dormir, pausar o crashear el núcleo no toca la ruta. |
| D2 | **Checkpoint = nodo resuelto, guardado a disco en el momento de la resolución** | El conjunto de checkpoints ES `resueltos[]`. El guardado atómico ya existe (`GameEngine.maybeAdvanceRoute` guarda en cada cambio); esta spec lo convierte en contrato y lo audita. Sin esquema nuevo. |
| D3 | **GPS = avance, no dirección** (decisión 20 nov) | El paso real es la única fuente de avance. La dirección la decide el camino del juego. Se retira el conductor 1:1 (`applyJoypadFromBearing`) como conductor GPS. |
| D4 | **Pathfinding con los datos de colisión del propio juego, solo lectura** | El camino se calcula sobre las casillas transitables del mapa actual, leídas de los datos del usuario como hace la 009 con sus tablas: localizar por estructura, validar, nunca un offset a ciegas. Sin datos de colisión, no se inventa camino. |
| D5 | **Auto-desatorar a los 3 s + botón Desatorar** (decisión 20 nov) | Si el sprite no avanza aunque lleguen pasos, se desatora solo. El botón da un paso atrás sin que el jugador camine hacia atrás en la vida real. |
| D6 | **Modo Seguro** (decisión 20 nov) | Dos partes: la colocación de nodos nunca pide cruzar una calle peligrosa ni caminar en sentido contrario; en runtime, si el GPS marca calle peligrosa, el sprite se pausa y avisa. |
| D7 | **Contrato de modo** (decisión 20 nov) | Modo mapa automático y modo emulador manual blindado. Las transiciones las manda el estado del emulador (016); el modo manual nunca cambia solo. |
| D8 | **Una ruta activa por juego** (`game_key`, 004 §6) | La ruta maestra es spec del MVP, no un slice más. Cada juego tiene su ruta; solo una está activa. |

## 3. Modelo conceptual

### 3.1 La ruta maestra

La secuencia de nodos de la 004, generada una vez por perfil y ancla
(determinista, POI-first, §7.2 de la 004), es la ruta maestra del juego.
No se regenera, no se reordena, no se mueve: los nodos son fijos. Lo
que cambia es la posición del jugador dentro de ella (`posicion`,
que puede bajar) y lo que ya resolvió (`resueltos[]`, que solo crece).
La 004 ya está cerrada en host (slices 3, 4, 5, 6b); esta spec no la
reescribe, la corona: define qué es un checkpoint, dónde vive la ruta
y cómo se camina por ella.

### 3.2 Checkpoint

Un checkpoint es un nodo resuelto. Formalmente:

- El checkpoint nace cuando `RouteProgress.evaluate` marca el nodo
  como resuelto (llegada + consumo + destino bien, 004 §10).
- En ese mismo momento, `maybeAdvanceRoute` escribe
  `progress_<rom_key>.json` de forma atómica (`.tmp` → `.bak` →
  rename). La escritura es parte de la resolución, no un paso aparte:
  un nodo no se considera resuelto hasta que su checkpoint está en
  disco.
- La lista de checkpoints ES `resueltos[]` del JSON (esquema v1, sin
  cambios). `saltados[]` (válvula 6b) se conserva aparte: un nodo
  saltado no es un checkpoint.
- Al cargar la ROM, `GameEngine.setRoute` restaura `posicion`,
  `resueltos[]` y `saltados[]` desde el disco ANTES de evaluar ningún
  fix. Un progreso corrupto o de otra partida se rechaza con motivo y
  se empieza en 0 (004 §10); nunca se aplica a medias.

**Regla del sueño.** El problema que Miguel señaló el 27 nov — "si el
emulador se duerme y no se entera al llegar, se pierde el avance en el
mapa real" — se resuelve así: la evaluación de la ruta
(`maybeAdvanceRoute`) corre sobre fixes GPS y snapshots ROM, y cada
cambio queda en disco en ese instante. Si el emulador se duerme, no se
evalúa nada nuevo, pero nada de lo ya evaluado se pierde: ya está
escrito. Al despertar, la evaluación se reanuda en el siguiente fix
con el snapshot nuevo; lo guardado no se re-evalúa ni se re-escribe.
El sueño del núcleo no puede borrar un checkpoint porque el checkpoint
no vive en el núcleo.

### 3.3 Avance vs dirección

Hoy el GPS dirige: `MainActivity.applyJoypadFromBearing` convierte el
rumbo del movimiento real en una dirección del D-Pad, 1 a 1. Eso es el
bug de diseño del 20 nov: el sprite camina en la dirección en la que
camina el jugador y se pega a la primera pared.

Con la 019:

- El paso real (`onRealStep`, podómetro) es la única fuente de avance:
  cada paso nuevo consume la siguiente dirección del camino y la
  inyecta en el D-Pad. Sin paso real no hay avance del sprite por GPS.
- La dirección la decide el camino (§3.4). El jugador puede caminar
  hacia donde quiera en la vida real; el sprite sigue su camino en el
  juego. Si el jugador se detiene (gente, coche), el sprite espera: no
  hay pasos, no hay avance, no hay atasco.
- El joystick manual no se toca: en Modo Sofá y en el emulador manual
  el jugador dirige como siempre. El camino solo conduce el D-Pad en
  `GPS_REAL`.
- El escritor único del joypad no cambia: sigue habiendo un solo
  `updateJoypad()` (`MainActivity.java:2700`); el camino es un
  productor más de dirección, no un segundo escritor.

### 3.4 El camino (pathfinder)

- **Entrada:** mapa actual (`grupo`, `número` — `getCurrentMap()`),
  casilla ROM actual del jugador, casilla destino.
- **Datos:** las casillas transitables del mapa actual, leídas de los
  datos del usuario (mismo principio que la 009: localizar por
  estructura, validar rangos, nunca un offset a ciegas). Si no se
  localizan los datos de colisión del mapa actual, no hay camino (M4).
- **Algoritmo:** BFS sobre la rejilla del mapa (los mapas son
  pequeños; A* no aporta nada y es más difícil de probar en host).
- **Salida:** lista de direcciones (arriba/abajo/izquierda/derecha)
  por casilla, del origen al destino.
- **Destino:** lo elige el jugador. Por defecto, el siguiente nodo:
  su ancla real se proyecta a la casilla transitable más cercana
  dentro del mapa actual. Cuando la 005 declare destinos reales, el
  destino declarado del nodo (`map_id` + casilla) pasa a ser el
  destino por defecto sin cambiar código de camino (M5).
- **Recálculo:** al cambiar el mapa actual, al atascarse (M6), o al
  elegir otro destino. El camino no persiste: se recalcula por mapa y
  por destino; perderlo al cerrar la app no pierde nada (el siguiente
  nodo sigue siendo el destino por defecto).
- **Implementación:** Java puro, sin Android, testeable en host con
  mapas sintéticos (como `RouteProgress`).

### 3.5 Atasco y desatorar

- **Detección:** llegan pasos reales (`onRealStep`) pero la posición
  ROM no cambia durante más de 3 s. La posición ROM es la señal, no
  el GPS: si el sprite no se mueve en el juego, está atascado, aunque
  el GPS se mueva.
- **Auto-desatorar:** un paso lateral (la primera dirección libre que
  no sea retroceder por el camino) + recalcular el camino. Una vez por
  atasco; si el recálculo no da camino, el sprite se pausa y avisa.
- **Botón Desatorar:** el sprite da un paso atrás por el camino, sin
  que el jugador camine hacia atrás en la vida real. Con enfriamiento
  (no se puede spamear): un uso por atasco detectado o por pulsación
  con pausa entre usos.
- **Relación con la 004:** el anti-atasco R7 (3 intentos de 300 ms en
  `enter`/`talk`) sigue como está: es para la acción automática del
  nodo, no para el camino. El desatorar de la 019 es para el
  desplazamiento.

### 3.6 Modo Seguro

Dos partes, como se decidió el 20 nov:

1. **Colocación (generación de nodos):** dos nodos consecutivos deben
   ser alcanzables a pie sin pedirle al jugador que cruce una vía
   primaria o que camine en sentido contrario. Es una restricción del
   generador de rutas (`RouteGenerator`): al colocar un nodo, si el
   tramo desde el nodo anterior cruza una vía clasificada como
   primaria/secundaria/troncal en los datos OSM que la app ya descarga
   (la clasificación ya existe: `RoadClass` en `OsmDataFetcher`,
   `MOTORWAY/TRUNK/PRIMARY/SECONDARY/...` con `isMajor()` para
   motorway/trunk/primary/secondary — PR #13, rama `019-parser-vias`),
   se descarta ese anclaje y se busca otro. Caminar por calles
   residenciales y cruzar por pasos peatonales no es cruzar una calle
   peligrosa: la restricción es sobre vías primarias, no sobre
   cualquier cruce.
2. **Runtime:** si el fix GPS cae sobre o junto a una vía primaria /
   secundaria / troncal (distancia al eje de la vía menor que el radio
   de seguridad), el sprite se pausa y la app avisa: "Espera, camina
   tranquilo". Se reanuda solo al alejarse de la vía. La detección usa
   los datos OSM que la app ya tiene en memoria (`OsmAccumulator`),
   no una llamada nueva de red.

### 3.7 Contrato de modo

Estados (lo que ya existe, 016 slice 4, `MainActivity:3212-3223`):

- `onEmulatorStateChanged`: `BATTLE` → pantalla completa,
  `MAP` → vista de mapa. `INTRO`/`BOOT` no abren el mapa;
  `MENU`/`PAUSE` no cambian la vista.

Lo que falta y define esta spec (M10):

- **Dos modos de vista, explícitos:** `MODO_MAPA_AUTO` (por defecto
  al activar el modo mapa en Ajustes) y `MODO_EMULADOR_MANUAL`
  (elegido por el jugador con el conmutador de vista,
  `btnModeSwitch` / `setupModeSwitch`, `MainActivity:2932`; la
  elección persiste en la pref `view_ppu_full`, `:1799`).
- **Blindaje:** en `MODO_EMULADOR_MANUAL`, ningún cambio de estado
  del emulador cambia la vista. El jugador eligió el emulador y el
  emulador no lo revierte. Solo el jugador vuelve al mapa.
- **Auto:** en `MODO_MAPA_AUTO`, las transiciones son automáticas:
  mundo abierto → mapa; casa, centro, gym, cueva, mar, batalla o NPC
  → emulador a pantalla completa; al terminar la interacción, vuelta
  al mapa. Todo sin tocar nada.
- **Persistencia del modo:** la elección manual/auto es un ajuste del
  usuario (Ajustes), no parte del archivo de ruta. Sobrevive a
  cerrar la app. El cambio manual queda registrado como elección, no
  como estado transitorio.
- **El diálogo de Oak que se repetía era el jugador picando a la A
  sin leer (aclaración 20 nov): no es un bug de modo y no se toca.**

## 4. Reglas funcionales

- **M1 — Checkpoint durable:** todo cambio de progreso se escribe a
  disco antes de considerarse hecho. La restauración al cargar la ROM
  es total (`posicion` + `resueltos[]` + `saltados[]`) y ocurre antes
  de evaluar ningún fix.
- **M2 — El sueño no pierde avance:** si el emulador se duerme, la
  evaluación se reanuda en el siguiente fix con el snapshot nuevo.
  Lo guardado no se re-evalúa ni se re-escribe.
- **M3 — Un paso real = un paso en el camino:** el paso avanza al
  sprite una casilla por el camino. Sin camino no hay avance por GPS
  (el sprite espera; el jugador sigue en Modo Sofá si quiere).
- **M4 — Sin camino inventado:** sin datos de colisión del mapa
  actual, no se calcula camino. Nunca se dirige al sprite por una
  ruta adivinada.
- **M5 — Destino:** lo elige el jugador; por defecto, el siguiente
  nodo (su ancla → casilla transitable más cercana en el mapa actual).
  Con la 005, el destino declarado del nodo es el destino por
  defecto, sin cambiar código de camino.
- **M6 — Atasco:** más de 3 s de pasos sin cambio de posición ROM ⇒
  auto-desatorar (paso lateral + recalcular, una vez por atasco). Si
  no hay camino tras recalcular, pausa + aviso.
- **M7 — Botón Desatorar:** un paso atrás por el camino, sin caminar
  hacia atrás en la vida real. Con enfriamiento entre usos.
- **M8 — Modo Seguro (colocación):** el generador no coloca dos nodos
  consecutivos cuyo tramo exija cruzar una vía primaria/secundaria/
  troncal ni caminar en sentido contrario.
- **M9 — Modo Seguro (runtime):** fix sobre o junto a una vía
  primaria/secundaria/troncal ⇒ el sprite se pausa y avisa
  "Espera, camina tranquilo"; se reanuda al alejarse.
- **M10 — Contrato de modo:** en manual, ningún cambio de estado del
  emulador cambia la vista; en auto, las transiciones son automáticas
  y vuelven al mapa al terminar la interacción.

Las reglas R1–R10 de la 004 siguen vigentes sin cambios (anclaje,
POI-first, triple validación R3, desbloqueo R4, anti-skip R5,
re-enganche R6 solo hacia atrás ≤ 120 m, anti-atasco R7, monotonicidad
R8, `enter`/`talk` automáticos R9, fin y válvula de escape R10).
`map_id = grupo * 256 + mapa` sigue provisional en la única función
`RouteValidator.mapIdOf`, pendiente del volcado POCO (005): corregirla
después es un cambio de una línea.

## 5. Datos y persistencia

- `route_[game_key].json`: sin cambios (004 §6).
- `progress_<rom_key>.json` (esquema v1): **sin cambios**. La lista
  `resolved` ES la lista de checkpoints; `posicion` es la posición
  actual; `skipped` (6b) se conserva. No hace falta un esquema v2: un
  checkpoint no es un dato nuevo, es un nodo resuelto con su escritura
  en disco convertida en contrato (M1).
- El camino no persiste (se recalcula por mapa y destino).
- El destino elegido es estado de sesión: se pierde al cerrar la app
  y el siguiente nodo vuelve a ser el destino por defecto.
- La elección manual/auto de vista es un ajuste de usuario, no parte
  del archivo de ruta.
- No se usa SQLite ni SharedPreferences para el progreso (004 §10:
  el progreso pertenece junto a su archivo de ruta).

## 6. Criterios de aceptación

### Verificables en host

1. Pathfinder con mapas sintéticos: camino directo sin paredes;
   rodeo por un obstáculo; mapa sin salida ⇒ sin camino (M4), nunca
   un camino inventado; recálculo tras cambio de mapa.
2. Un paso real consume una dirección del camino; sin camino, el paso
   no mueve el sprite por GPS (M3).
3. Atasco simulado (pasos sin cambio de posición ROM > 3 s) ⇒
   auto-desatorar con paso lateral + recálculo (M6); botón Desatorar
   da un paso atrás con enfriamiento (M7).
4. Checkpoint: matar el proceso y reabrir restaura `posicion`,
   `resueltos[]` y `saltados[]` idénticos; un progreso corrupto se
   rechaza con motivo (M1, M2).
5. Suite host completa, 0 fallos.

### Verificables en dispositivo (POCO, sesión de calle)

6. Caminar hacia el siguiente nodo avanza la historia: `posicion`
   sube, el nodo queda resuelto y su checkpoint está en disco
   (`progress_<rom_key>.json` con el nodo en `resolved`).
7. Retroceder físicamente vuelve: `posicion` baja (re-enganche R6) y
   los `resueltos[]` quedan intactos (R8).
8. El sprite no se pega a las paredes del juego en una caminata real
   por calles del juego; si se atasca, se desatora solo en ≤ 3 s.
9. El botón Desatorar funciona sin caminar hacia atrás.
10. Modo Seguro: en una vía primaria el sprite se pausa y avisa
    "Espera, camina tranquilo"; al alejarse, se reanuda.
11. Modo manual blindado: con el emulador manual elegido, entrar en
    batalla no saca al jugador del emulador; en modo auto, al terminar
    la batalla vuelve al mapa solo.
12. Gate 009 (el fix `b071f547` ya vive en la línea consolidada
    `004-slice-5` @ `1a3ddd0`, fusionado el 2 dic): encuentro real en
    ruta 29 con especie/nivel de la tabla; sin encuentro en
    interiores; guardado intacto.

## 7. Fuera de alcance

- 005 (destinos reales por banderas; cuando llegue, M5 cambia solo el
  destino por defecto, sin tocar el camino).
- 008 guardado Gen 1 y prueba destructiva (`pm clear`).
- 007 caminar el cuarto de Gen 1 en DMG.
- 020 slices 3 (video, triple-búfer + vsync) y 4 (timing fino): HECHOS
  en host (PRs #11 y #12); fuera de esta spec, solo quedan sus gates
  POCO. Deuda restante de la capa 1: RTC MBC3.
- Nombres de calles o etiquetas en el mapa (018 D1: cero texto).
- Cambiar la pantalla del emulador (BATTLE/pantalla completa) salvo
  lo que manda M10.
- Cambiar la capa de datos OSM (query Overpass, caché, clasificación).
- Batalla con UI propia; eventos secundarios congelados (§8).
- GBA / arquitecturas de 32 bits.

## 8. Dependencias

- **004** — cerrada en host (slices 3, 4, 5, 6b). Base de la ruta.
- **009 slice 3** — disparo fiel por paso real (fusionado, PR #4;
  consolidado en `004-slice-5` @ `1a3ddd0` con el fix de enlace
  `b071f547`: `wild_routine.cpp` en `CMakeLists.txt`). Su gate POCO
  sigue pendiente (sesión de calle, criterio 12).
- **016** — estado del emulador (`BOOT/INTRO/MAP/BATTLE/MENU/PAUSE`)
  e identidad de mapa por perfil.
- **017/018** — avatar propio y mapa ilustrado (el destino se elige
  sobre el pergamino, sin texto).
- **020 slices 1–4** — emulación pulida en host: slice 1 APU (PR #8),
  slice 2 audio Java (PR #9), slice 3 video (PR #11), slice 4 timing
  fino (PR #12). Capa 1 cerrada en host; solo quedan los gates POCO.
- **019-parser-vias** — clasificación vial `RoadClass` en
  `OsmDataFetcher` (PR #13, rama basada en `004-slice-5`):
  prerrequisito de M8/M9 ya hecho; los slices de la 019 lo usan, no
  lo definen.
- **015 B4/B5** — verdad GPS (`WalkFilter`, pausa a más de 7 km/h) y
  geovalla de agua (fuerza Modo Sofá a menos de 20 m).

## 9. Notas de implementación — lo que ya existe (verificado 2026-11-29;
re-verificado 2026-12-07 sobre la línea consolidada `004-slice-5` @
`0293a40`, host C++ 347 / Java 768 comprobaciones, 0 fallos)

- `GameEngine.maybeAdvanceRoute` guarda el progreso en cada cambio
  (`GameEngine.java:472`); la restauración al cargar la ROM está
  en `setRoute` (`:550-575`: carga `progress_<rom_key>.json`, progreso
  inválido se rechaza con aviso y se empieza en 0). La 019 lo audita
  y lo convierte en contrato, no lo reescribe.
- `MainActivity.onEmulatorStateChanged` reacciona a `BATTLE`/`MAP`
  (`MainActivity.java:3212`); el blindaje del modo manual NO
  existe: hoy cualquier cambio de estado cambia la vista.
- `MainActivity.applyJoypadFromBearing` (`:2601`, llamada en `:2591`)
  es el conductor GPS 1:1 actual; lo sustituye el camino en el slice
  1. El joystick manual y el escritor único `updateJoypad()` (`:2700`)
  no se tocan.
- `ControlModeManager`: modos `GPS_REAL`/`SOFA`; la geovalla de agua
  fuerza Sofá a menos de 20 m; sin GPS fuerza Sofá.
- `GameEngine.onRealStep` (`:642`) recibe el paso del podómetro solo
  en `GPS_REAL`; ahí cuelga el disparo 009 y colgará el avance por el
  camino.
- No hay pathfinding en el árbol (grep 2026-12-06 sobre la línea
  consolidada: cero menciones de `pathfind`/`AStar`/`BFS` en `app/src`;
  la única mención en `specs/` es el diagnóstico de la 020).
- `map_id` provisional: `RouteValidator.mapIdOf` (una sola función).
