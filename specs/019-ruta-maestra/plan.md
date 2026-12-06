# plan.md — 019 Ruta Maestra

Estado: **BORRADOR** — spec en `specs/019-ruta-maestra/spec.md`,
escrita 2026-11-29, sesión dom 06:00. Pendiente de aprobación de
Miguel. Ningún slice se ejecuta hasta que la spec esté APROBADA.

**Revisado 2026-12-06** (sesión dom 06:00): los slices 3 y 4 de la 020
ya están hechos en host (PRs #11 y #12); el prerrequisito de M8/M9 ya
existe (`RoadClass`, PR #13); la línea base es la consolidada
`004-slice-5` @ `da0e89c` (host C++ 330 / Java 678, 0 fallos).

Regla de congelamiento (27 nov): ningún slice nuevo sin una
justificación de una línea y el OK de Miguel. Cada slice abajo trae la
suya.

## Orden

**La capa 1 ya está cerrada en host**: 020 slices 1–4 hechos (PRs
#8/#9/#11/#12, gates POCO pendientes) y consolidados en la línea
`004-slice-5` @ `1a3ddd0` junto con la 009 slice 3 (PR #4, con el fix
`b071f547`). Los merges #5, #4 y #7 ya están hechos; quedan abiertos
#8 → #9 → #11 → #12 → #13 (limpieza posterior, con build en PC tras
cada uno). El PR #2 está cerrado como superseded y no se fusiona.
Después de la aprobación de esta spec, los slices de la 019, en este
orden, sobre la línea consolidada. El prerrequisito de M8/M9 ya
existe: `RoadClass` (PR #13, rama `019-parser-vias`).

## Slice 1 — Pathfinder + avance dirigido

**Justificación (una línea):** sin camino, el GPS sigue siendo
dirección 1:1 y el sprite se pega a la primera pared.

**Objetivo:** el paso real mueve al sprite por el camino del juego;
la dirección la decide el camino, no el rumbo del GPS.

**Archivos previstos**
- `app/src/main/java/com/gpsquest96/route/Pathfinder.java` (nuevo,
  Java puro, sin Android): BFS sobre casillas transitables, con
  mapas sintéticos para host tests.
- `app/src/main/cpp/core/collision.{h,cpp}` (nuevo) + JNI de solo
  lectura: localiza las casillas transitables del mapa actual por
  estructura (mismo principio que `wild_table.cpp`); sin datos, vacío.
- `app/src/main/java/com/gpsquest96/emulator/GameEngine.java`:
  consumir el camino en `onRealStep` (un paso = una dirección).
- `app/src/main/java/com/gpsquest96/ui/MainActivity.java`: el camino
  sustituye a `applyJoypadFromBearing` como conductor GPS en
  `GPS_REAL`; el joystick manual y `updateJoypad()` no se tocan.
- `tools/host-test/java/test/hosttest/PathfinderHostTest.java`
  (nuevo) + `test_collision.cpp` (nuevo).

**Tareas**
1. Localizar y validar las casillas transitables del mapa actual
   (solo lectura; mapa sin datos ⇒ sin camino, M4).
2. BFS origen → destino; salida: lista de direcciones por casilla.
3. Destino por defecto: siguiente nodo (ancla → casilla transitable
   más cercana en el mapa actual); destino elegible por el jugador
   (tap en el mapa ilustrado, sin texto).
4. Recalcular al cambiar de mapa o de destino.
5. Host tests + `assembleDebug --offline` en PC.

**Criterio de salida:** host verde; en POCO, caminar mueve al sprite
por las calles del juego sin pegarse a las paredes (criterios 6 y 8
de la spec).

## Slice 2 — Auto-desatorar + botón Desatorar

**Justificación (una línea):** el atasco en calle es inseguro si el
jugador tiene que resolverlo caminando hacia atrás o cruzando.

**Objetivo:** el sprite se desatora solo a los 3 s; el botón da un
paso atrás sin caminar hacia atrás en la vida real.

**Archivos previstos**
- `app/src/main/java/com/gpsquest96/emulator/GameEngine.java`:
  detección de atasco (pasos sin cambio de posición ROM > 3 s).
- `app/src/main/java/com/gpsquest96/ui/MainActivity.java`: botón
  "Desatorar" + aviso; enfriamiento entre usos.
- `tools/host-test/java/test/hosttest/UnstuckHostTest.java` (nuevo).

**Tareas**
1. Detectar atasco por posición ROM (no por GPS).
2. Auto-desatorar: paso lateral + recalcular (una vez por atasco);
   si no hay camino, pausa + aviso.
3. Botón: un paso atrás por el camino, con enfriamiento.
4. Host tests + gate POCO (criterio 9).

**Criterio de salida:** host verde; en POCO, un atasco provocado se
resuelve solo en ≤ 3 s y el botón funciona sin caminar hacia atrás.

## Slice 3 — Modo Seguro

**Justificación (una línea):** el juego no puede pedirle al jugador
que cruce una calle peligrosa ni que camine en sentido contrario.

**Objetivo:** la colocación de nodos evita vías primarias; en
runtime, el sprite se pausa y avisa cerca de una vía primaria.

**Archivos previstos**
- `app/src/main/java/com/gpsquest96/route/RouteGenerator.java`:
  restricción de colocación (descartar anclajes cuyo tramo cruce una
  vía primaria/secundaria/troncal).
- `app/src/main/java/com/gpsquest96/emulator/GameEngine.java` +
  `app/src/main/java/com/gpsquest96/ui/MainActivity.java`: pausa por
  vía primaria con los datos OSM ya en memoria + aviso "Espera,
  camina tranquilo".
- `tools/host-test/java/test/hosttest/SafeModeHostTest.java` (nuevo).

**Tareas**
1. "Vía peligrosa" YA está definida: `RoadClass.isMajor()`
   (motorway/trunk/primary/secondary, PR #13) sobre los datos OSM ya
   descargados; este slice solo fija el radio de seguridad.
2. Restricción del generador con host tests (nodo descartado si el
   tramo cruza vía primaria).
3. Pausa en runtime + reanudación al alejarse.
4. Host tests + gate POCO (criterio 10).

**Criterio de salida:** host verde; en POCO, el sprite se pausa en
una vía primaria y se reanuda al alejarse.

## Slice 4 — Contrato de modo blindado + auditoría de checkpoints

**Justificación (una línea):** sin blindaje, el modo manual se
revierte solo y el mapa salta sin control; sin auditoría, un
checkpoint podría no estar en disco cuando se cree que sí.

**Objetivo:** el modo emulador manual nunca cambia solo; el modo auto
vuelve al mapa al terminar la interacción; cada checkpoint queda
verificado en disco.

**Archivos previstos**
- `app/src/main/java/com/gpsquest96/ui/MainActivity.java`: flag
  manual/auto persistente como ajuste; `onEmulatorStateChanged` solo
  cambia la vista en modo auto.
- `app/src/main/java/com/gpsquest96/emulator/GameEngine.java`:
  auditoría de `maybeAdvanceRoute`/`setRoute` (M1/M2): restaurar
  antes de evaluar; guardar en cada cambio; log de checkpoint.
- `tools/host-test/java/test/hosttest/ModeContractHostTest.java`
  (nuevo).

**Tareas**
1. Modo manual blindado: ningún cambio de estado cambia la vista.
2. Modo auto: transiciones automáticas + vuelta al mapa.
3. Auditoría de checkpoints: matar y reabrir restaura idéntico;
   progreso corrupto se rechaza con motivo.
4. Host tests + gate POCO (criterios 4, 7 y 11).

**Criterio de salida:** host verde; en POCO, el modo manual no se
revierte solo y el modo auto vuelve al mapa tras cada interacción.

## Después de la 019

- **005** (gating por banderas reales, bloqueado por el volcado POCO):
  cuando declare destinos, M5 cambia solo el destino por defecto.
- **008** (prueba destructiva + guardado Gen 1) y **007** (caminar el
  cuarto de Gen 1 en DMG): siguen en la cola, después de la ruta.
- **RTC MBC3**: única deuda restante de la capa 1 (los slices 1–4 de
  la 020 ya están hechos en host).
