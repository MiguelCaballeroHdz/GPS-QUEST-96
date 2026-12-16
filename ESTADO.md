# GPS Quest '96 - Estado Actual

## Dónde estamos
- App: GPS Quest '96 (com.gpsquest96), emulador genérico, sin referencias a terceros
- Lotes COMPLETOS: 1 (strings), 6+6b (repo limpio, 51 archivos en carpeta privada), 2 (BLE genérico), 3 (comentarios cosméticos)
- Build: assembleDebug verde, APK verificado
- Limpieza legal: 7/9 cambios Lote 3 ya estaban en objetivo

## 2026-12-02 — 004-slice-5 completa + gate POCO 5 min (capa 1 cerrada en dispositivo)

- Rama `004-slice-5` @ `1a3ddd0`: fusionados 6b, 009-slice-3, 020-diag y 020 slices 1–4; commit de consolidación con la resolución de conflictos (MainActivity + run-java.ps1), los archivos de avance de ruta (004 slice 3, solo lectura) y `tools/poco-safe-test.ps1` (respaldo antes de `connectedDebugAndroidTest`, que desinstala la app). PR #2 cerrado como superseded (sus cambios ya viven aquí); PR #4, #5 y #7 marcados merged por el push; #8, #9, #11 y #12 siguen abiertos (limpieza posterior).
- Gate POCO 5 min (22:15–22:20, 233 toques a A): FPS 59,7–59,8 (PUMP012, 26 muestras), 59,8 fps sostenidos; AUD012 underruns=0, errEscritura=0, AudioTrack sin liberar; gfxinfo 905 frames, 4 janky (0,44 %); PSS 172 MB; 0 FATAL/ANR/crash; transiciones BATTLE↔MAP correctas. Matiz: sin grabación de audio (screenrecord no soporta audio): evidencia por underruns, no por escucha.
- Pendiente calle: encuentro GPS real en ruta 29 (ruta sin ancla, 0 nodos) + §7.7 de la 004 y criterios 6–9 de la 019. Flood `newPosition > limit` solo en arranque en frío sin datos, defecto preexistente sin tocar.
- 019 BORRADOR (PR #10): deriva — slice 4 ya fusionado (el plan lo lista como deuda), refs §9 obsoletas; bloqueo M8/M9: solo `Kind.HIGHWAY` genérico, sin primary/secondary/trunk. Decisión de Miguel 2026-12-02: ampliar el parser OSM (rama `019-parser-vias` desde 004-slice-5, cambio acotado en `OsmDataFetcher` + host test; nada de M8/M9 hasta aprobar la spec).

## 2026-12-03 — 019-parser-vias hecho por Miguel en su PC + verificado (sesión vie 4 dic 06:00)

- Rama `019-parser-vias` @ `daa4374` (commit de Miguel, 3 dic 20:35, sobre `004-slice-5` @ `da0e89c`): `OsmDataFetcher.RoadClass` (MOTORWAY/TRUNK/PRIMARY/SECONDARY/TERTIARY/RESIDENTIAL/SERVICE/OTHER/NONE) con `isMajor()` (motorway/trunk/primary/secondary) y `fromHighwayTag` (recorta `_link`, `living_street`/`unclassified` → RESIDENTIAL); `OsmElement.roadClass` se rellena al parsear el JSON de Overpass solo para `Kind.HIGHWAY`. `Kind.HIGHWAY` se mantiene: mapa y render sin cambios; nada de M8/M9 todavía (la spec 019 sigue en borrador, PR #10, sin aprobar).
- Verificación (sesión vie 4 dic 06:00, en esta VM, JDK 17 + g++): suite Java completa OK, `OSM CLASSIFY HOST TEST OK (79 comprobaciones)` — 16 nuevas — 0 fallos; suite C++ completa OK, 0 fallos. `assembleDebug` no verificable aquí (falla por Maven/Gradle, como siempre): falta build en PC + gate POCO. PR a `004-slice-5` abierto en esta sesión.
- Ramas en origin pendientes de instalar tras el gate de la 019: `fix/osm-overpass-body` @ `43a5cf7` (rechaza HTTP 200 sin JSON; no mueve la cámara sin escena) y `perf/osm-cache-100m` @ `4c6b393` (caché de corredor por celda ~111 m).

## 2026-12-07 — 019 slice 1 pathfinder (sesión lun 7 dic 06:00)

- Spec 019 APROBADA por Miguel el 6 dic 22:06 (en chat; PR #10 sigue abierto y se actualiza aparte). PR #13 fusionado por Miguel mismo el 7 dic 04:15 UTC (merge `0293a40` en `004-slice-5`): `RoadClass` ya vive en la línea consolidada. Base de este slice: `004-slice-5` @ `0293a40`.
- Rama `019-slice-1-pathfinder`: `Pathfinder.java` (BFS sobre casillas transitables, `findPath` + `nearestWalkable`), `PathFollower.java` (un paso real = una dirección; señal de atasco >3 s para el slice 2), `CollisionGrid.java` + `CollisionPermission.java` (suelo $00 y hierba $18 transitables a pie; pared $07 y agua $29 bloqueadas; lo demás bloquea, M4), `collision.{h,cpp}` + JNI `nativeGetCollisionGrid` (costura real; el localizador aún no existe), `GameEngine.setPathDestination`/`consumePathStep` (el paso consume una dirección y la entrega al listener en el hilo principal) y `MainActivity.onPathDirection` (pulso de cruceta 350 ms, mismo patrón que el auto-A). `updateJoypad()` no se toca.
- Transición del conductor GPS: con camino activo, el rumbo NO pisa la cruceta (la llevan los pasos); sin camino, el conductor por rumbo sigue como antes, para no dejar el GPS sin conductor hasta que la 005 pinne la rejilla. Cuando la rejilla exista, el fallback se retira y el camino será el único conductor GPS.
- Verificación (en esta VM, JDK 17 + g++): suite Java completa OK, 768 comprobaciones, 0 fallos (`PathfinderHostTest` 38 + `PathFollowerHostTest` 28, nuevas); suite C++ completa OK, 347 comprobaciones, 0 fallos (`test_collision` 17, nuevas). `native_bridge.cpp` con `g++ -fsyntax-only`: solo los 2 errores preexistentes del stub Renderer. `javac` contra android.jar API 34: 122 errores en base y tras el slice, todos preexistentes (R, Material, androidx), ninguno nuevo. `assembleDebug` no verificable aquí (falla por Maven/Gradle, como siempre): falta build en PC + gate POCO.
- BLOQUEO (no simulado): el localizador de la rejilla (`GetCoordTileCollision` por firma + llamada controlada, patrón wild_routine) se pinna con el volcado POCO de la 005. Hoy `lookup()` devuelve NOT_FOUND (M4) y en el dispositivo no hay camino todavía: el GPS sigue con el rumbo y los criterios 6 y 8 de la spec esperan a la 005. Siguiente: slice 2 (auto-desatorar + botón Desatorar) cuando haya rejilla, o la 005. Los merges #8 → #9 → #11 → #12 y el `git rm` del código muerto siguen pendientes de la PC de Miguel; PR #2 sin tocar (cerrado como superseded).

## 2026-12-09 — 019 slice 2 auto-desatorar + botón Desatorar (sesión mié 9 dic 06:00)

- Base de este slice: `019-slice-1-pathfinder` @ `ee2db45` (PR #14, abierto). Rama `019-slice-2-unstuck`, PR #15 (`019-slice-2-unstuck` → `019-slice-1-pathfinder`).
- `UnstuckHandler.java` (nuevo, Java puro): paso lateral (M6, primera dirección libre perpendicular a la del camino, nunca retroceder; null si las dos están bloqueadas) + botón Desatorar (M7, un paso atrás por el camino con enfriamiento de 5 s; el enfriamiento solo corre cuando el paso se da). `PathFollower`: `nextDirection()`/`lastDirection()`/`stepBack()` (deshace la última dirección y devuelve su opuesta; el siguiente paso retoma el camino) + intento de auto-desatorar una vez por atasco (se rearma cuando la posición ROM vuelve a cambiar).
- `GameEngine.consumePathStep`: si el sprite lleva >3 s sin cambiar de posición ROM y aún no se intentó en este atasco, se gasta el paso real en el paso lateral y se recalcula el camino desde la casilla esperada; sin paso lateral o sin camino tras recalcular, el camino se limpia (el sprite se pausa, M3) y se avisa con `onPathPaused()` (nuevo método default del listener). `pressUnstuckButton()` (nuevo) devuelve el resultado del botón con su dirección o su enfriamiento. `MainActivity`: botón "Desatorar" (abajo a la izquierda, en el hueco del joystick, que en GPS Real está oculto; solo visible con camino activo, refresco en el HUD cada 1 s) + mismo pulso de cruceta de 350 ms del camino.
- Verificación (en esta VM, JDK 17 + g++): suite Java completa OK, 824 comprobaciones, 0 fallos (`UnstuckHostTest` 56, nuevas); suite C++ completa OK, 347 comprobaciones, 0 fallos (sin cambios C++). `javac` contra android.jar API 34: 100 errores en base y tras el slice, todos preexistentes (R sin generar, Material, androidx), ninguno nuevo. `assembleDebug` no verificable aquí (falla por Maven/Gradle, como siempre): falta build en PC + gate POCO.
- Gate POCO pendiente (criterio 9): un atasco provocado se resuelve solo en ≤ 3 s y el botón funciona sin caminar hacia atrás. El criterio 8 (sin pegarse a las paredes) y el 6 siguen esperando al volcado POCO de la 005 (sin rejilla no hay camino en el dispositivo). Siguiente: slice 3 (Modo Seguro). Los merges #8 → #9 → #11 → #12 (+ #14) y el `git rm` del código muerto siguen pendientes de la PC de Miguel; PR #2 sin tocar (cerrado como superseded).

## 2026-12-11 — 019 slice 3 Modo Seguro (sesión vie 11 dic 06:00)

- Base de este slice: `019-slice-2-unstuck` @ `8166d1b` (PR #15, abierto). Rama `019-slice-3-safemode`, PR → `019-slice-2-unstuck`.
- `SafeModeGuard.java` (nuevo, Java puro): geometría M8/M9 sobre los datos OSM ya en memoria — distancia a la vía mayor más cercana (`RoadClass.isMajor()`, PR #13), cruce de tramo contra vía mayor, y estado de pausa con histéresis (pausa a ≤15 m, reanuda a >25 m). Sin datos no se inventa pausa (M4).
- M8 en `RouteGenerator`: el POI elegido es el más cercano cuyo tramo desde el nodo anterior no cruce una vía mayor y que no caiga dentro del radio de seguridad; si ninguno es seguro, se para la colocación de POIs y manda el respaldo sintético (que tampoco coloca nodos dentro del radio).
- M9 en runtime: `MainActivity` evalúa la guarda en cada refresco del HUD (1 s) con el último fix y el acumulador OSM; `GameEngine.updateSafeMode` pausa el consumo de pasos del camino (el sprite espera, el camino se conserva), bloquea el botón Desatorar (`SAFE_PAUSED`) y avisa con `onSafeModeChanged` → "Espera, camina tranquilo"; al alejarse reanuda solo.
- Verificación (en esta VM, JDK 17 + g++): suite Java completa OK, 846 comprobaciones, 0 fallos (`SafeModeHostTest` 22, nuevas); suite C++ completa OK, 347 comprobaciones, 0 fallos (sin cambios C++). `javac` contra android.jar API 34 + R.jar viejo: 0 errores en GameEngine/SafeModeGuard/RouteGenerator/UnstuckHandler; en MainActivity solo símbolos R de las cadenas nuevas y del slice 2 (R.jar sin regenerar) y Material, todo preexistente de este método. `assembleDebug` no verificable aquí: falta build en PC + gate POCO.
- Gate POCO pendiente (criterio 10): junto a una vía primaria el sprite se pausa y avisa "Espera, camina tranquilo"; al alejarse, se reanuda. Los criterios 6, 8 y 9 siguen esperando al volcado POCO de la 005 (sin rejilla no hay camino en el dispositivo). Siguiente: slice 4 (contrato de modo blindado + auditoría de checkpoints). Los merges #8 → #9 → #11 → #12 (+ #14, #15) y el `git rm` del código muerto siguen pendientes de la PC de Miguel; PR #2 sin tocar (cerrado como superseded).

## Diagnóstico del núcleo — 2026-11-23 (spec 020, rama `020-diag-nucleo`)

Sesión lun 23 nov 06:00 (la del dom 22 nov se saltó por la pausa de tokens).
Método: lectura del núcleo + host tests nuevos + medición del audio del
video del gate POCO del 20 nov. Suite C++: 180 comprobaciones, 0 fallos
(`test_apu` 35 nuevas, `test_timing` 19 nuevas; `run.sh` corre todo con
`g++` en Linux). Detalle: `specs/020-pulir-emulacion/diagnostico-nucleo.md`.

- **HALLAZGO GORDO (APU): la lógica lee `regs_[]` con +0x10.** `write()`
  guarda en `regs_[address-0xFF10]`, pero length/envelope/sweep/duty/
  volumen/DAC leen el registro de 0x10 más arriba. Medido: **ch3 (wave)
  y ch4 (ruido) MUDOS siempre**; ch1/ch2 con tono/volumen/envelope del
  canal vecino. Además el LFSR de ruido va 16x rápido (código, no medible
  mientras el canal es mudo). Fix: slice 1 (reindexar + LFSR + timers).
- **Audio esclavo de la emu:** bomba `postDelayed(16 ms)` sin vsync,
  deuda que se descarta (tope 3 frames/tick, clamp 100 ms); si la emu va
  por debajo de 59,73 fps la APU produce menos de 44 100 muestras/s y el
  AudioTrack (≥46 ms) se vacía: cortes. Sin contador de underruns.
  `refreshAtlasSnapshot()` corre en cada tick del hilo de emulación.
  Fix: slice 2.
- **Video a medias:** el GL lee `displayBuffer_` (copia única sin lock,
  `memcpy` en VBlank) en vez del slot de `presentIndex_` del triple
  búfer. Fix: slice 3 (publicar por triple búfer + vsync).
- **Timing fino pendiente:** EI sin retardo, modo 3 fijo en 172, TIMA por
  umbral (no por flanco de DIV). Fix: slice 4. RTC MBC3 sigue pendiente
  (005, volcado POCO).
- **Bien:** PPU exacta (80/172/204, VBlank 65664, frame 70224, 59,73 fps),
  tabla de ciclos CPU, timers DIV/TIMA a 1x/2x, tasa de muestras 738/frame.
- **Video gate 20 nov (audio):** 185 silencios ≥50 ms en 407 s (mediana
  84 ms), irregulares: 55 en 150-180 s, ninguno en 120-150 s. Compatible
  con underruns sistemáticos, sin poder distinguirlo de descansos de la
  música solo con el audio.
- **Slice 1 — APU (mié 25 nov 06:00, rama `020-slice-1-apu`, PR abierto
  hacia `020-diag-nucleo`).** Reindexado `regs_[]` con constantes NR10..
  NR44 (D-APU-1), LFSR a divisor * 2^(shift+4) (D-APU-2), timers a periodo
  completo al disparar (D-APU-3), `while` en sequencer/timers (D-APU-4),
  NR52 limpia `nr50_`/`nr51_` (D-APU-5). Medido en host: ch3 suena a 546,
  ch4 suena (81 transiciones/s en el primer segundo), length ch1/ch2 corta
  a 16384 ciclos, envelope a 546 a 57344, sweep con overflow apaga el ch1.
  Suite C++: **189 comprobaciones, 0 fallos** (`test_apu` 35 -> 44).
  Gate POCO pendiente: la música suena completa (4 canales) y afinada.
- **Slice 2 — Audio Java (vie 27 nov 06:00, rama `020-slice-2-audio-java`,
  PR hacia `020-slice-1-apu`).** D-AUD-1: AudioTrack 4x el mínimo con
  suelo 32 KB (≈ 186 ms, antes ≈ 46 ms), `THREAD_PRIORITY_AUDIO`,
  contador de underruns con log AUD012 cada 5 s, sueño de 2 ms (antes 5 ms
  a ciegas) cuando el anillo está vacío. D-AUD-2: anillo APU 4096 -> 8192
  frames (≈ 186 ms), índices atómicos acquire/release, muestras tiradas
  contadas (`getDroppedSamples()`, JNI a Java). D-AUD-3: `join(2 s)` en
  `stopAudioThread()`, retorno de `write()` comprobado y contado. PUMP012
  ahora lleva los contadores de audio junto al FPS real. Host: `test_apu`
  44 -> 48 comprobaciones (anillo 8191 frames; 12 frames sin drenar tiran
  y la cuenta cuadra: conservadas + tiradas = producidas), suite C++
  **193 comprobaciones, 0 fallos**; Java nuevo `AudioStatsHostTest`.
  Gate POCO pendiente: 5 min de juego sin cortes (silencedetect sin
  rachas regulares) y AUD012 con underruns en 0.
- Siguiente: slice 3 (video: triple búfer + vsync) en la sesión del
  dom 29 nov 06:00; luego el slice 4, y con la emulación sólida, la
  spec 019.
- **Slice 3 — Video (lun 30 nov 06:00, rama `020-slice-3-video`,
  PR hacia `020-slice-2-audio-java`).** Cierre de la capa 1 en host.
  D-VID-1: `getFrameBuffer()` devuelve el slot del triple búfer marcado
  por `presentIndex_` (acquire); se retira `displayBuffer_` y el `memcpy`
  de VBlank — el GL ya no lee una copia que se sobrescribe mientras la
  sube (medio frame viejo y medio nuevo). D-VID-2: GL en
  `RENDERMODE_WHEN_DIRTY` con un render por vsync (`Choreographer`,
  sin throttle manual) y `refreshAtlasSnapshot()` fuera del tick de
  emulación (hilo propio `AtlasWorker`, cada 500 ms). Host:
  `test_cgb_ppu` 51 -> 71 comprobaciones (el present rota entre los 3
  slots, nunca es el draw, frame presentado estable mientras se dibuja
  el siguiente), suite C++ **213 comprobaciones, 0 fallos**; Java
  `javac` contra `android.jar` sin errores nuevos. Gate POCO pendiente:
  frames completos sin mitades, FPS estable 59,7. Siguiente: slice 4
  (timing fino CPU/PPU); luego la spec 019.
- **Slice 4 — Timing fino CPU/PPU (mié 2 dic 06:00, rama
  `020-slice-4-timing`, PR hacia `020-slice-3-video`).** Con este slice
  la capa 1 (emulación) queda cerrada en host: los 4 slices de la 020
  están hechos y verificados, solo quedan los gates POCO. D-TIM-1: EI
  con retardo de una instrucción (`imePending_`, consumido al empezar el
  step siguiente; DI lo cancela, RETI sigue inmediato). D-TIM-2: modo 3
  variable 172-289 según SCX % 8, ventana +6 y 6-11 por sprite
  (fórmula de Pan Docs), con modo 0 = 376 - modo 3 (la línea sigue en
  456 ciclos, el frame en 70224). D-TIM-3: TIMA por flanco de bajada de
  DIV (contador libre de 16 bits, bit según TAC, con glitches de
  escritura en TAC y DIV). Host: `test_lr35902` 23 -> 51 comprobaciones,
  `test_timing` 19 -> 33, suite C++ **255 comprobaciones, 0 fallos**;
  Java sin cambios; `native_bridge.cpp` `g++ -fsyntax-only` solo los 2
  errores preexistentes del stub Renderer. Gate POCO pendiente: juegos
  que sondean STAT y timers se comportan como hardware. Siguiente:
  spec 019 (GPS = avance, pathfinding, auto-desatorar, botón Desatorar,
  Modo Seguro, contrato de modo blindado), luego 005 (bloqueada por
  volcado POCO), 008 y 007.

## Estado vivo
Resumen de `memory/archivo/estado_actual-2026-11.md` + `tasks-2026-11.md`. Solo lo que sigue abierto.

**Motor**
- 007 CGB: slices 1-2 + timing parcial verdes; gate POCO parcial (Gen 2 en color, `CONTINUE` OK). Falta caminar el cuarto de Gen 1 en DMG; HDMA HBlank solo si el overworld falla.
- 008 Guardado real + `.pueblo`: slices 1-2 hechos; falta la prueba destructiva (`pm clear` u otro equipo) y guardar en Gen 1 (DMG).
- 009 B2 spawns: slices 1-2 hechos (tablas + mapa actual); slice 3 host-hecho el 2026-11-18 en rama `009-slice-3` (localizador por firma de las 4 rutinas + llamada controlada a `RandomEncounter` + verificacion del guion de batalla + puerta MAP de 016 + tregua 180 s; host tests 0 fallos). Pendiente: gate POCO (encuentro real en ruta 29 con especie/nivel de la tabla; sin encuentro en interiores; guardado intacto).
- B4 sprite OW: código y DMA de OAM listos; falta la foto del overworld en POCO (`hits=3` ya confirmado). Fix flips 2026-11-10 (rama `fix-sprite-flips`): flips OAM de la entrada TL cableados a `composeSprite` + giro inmediato sin esperar confirmación; host 33 comprobaciones, 0 fallos. El sprite ROM ya no se dibuja en el mapa desde 017 slice 1 (avatar propio de Miguel); la verificación de los flips en POCO queda sustituida por la del avatar.
- Deudas abiertas: APU (audio), timing fino CPU/PPU, RTC MBC3.

**Mapeo y avance**
- 004 POI-first: slices 0, 1, 2, 3, 4, 5, 6a y 6b hechos; la 004 queda cerrada en host (pendiente solo la verificación en calle).
- 004 slice 5 (2026-11-16): `enter`/`talk` automáticos (R7, R9) — `RouteAutoAction` (enrutado por acción, rumbo fix→nodo, secuencia anti-atasco 3 × 300 ms solo en MAP) + aviso `onRouteNodeAction` en `GameEngine` + auto-A con háptico 60 ms y paso a Modo Sofá para `use`/`battle`/`wait` en `MainActivity`; host 58 comprobaciones nuevas (`RouteAutoActionHostTest`), total 610, 0 fallos. `map_id` sigue provisional y la puerta de destino inactiva (todos NO_DEST). Dispositivo pendiente de sesión de calle en POCO (criterio §7.7; el plan citaba §7.12, que no existe).
- 004 slice 6b (2026-11-20): válvula de escape / R10 — `RouteProgress.skip(i)` + `saltados[]` (persistido como `"skipped"` opcional en `progress_<rom_key>.json`, esquema v1), solo lo ya alcanzado (índice ≤ `posicion`), rechazos con motivo; el re-enganche ya no vuelve a un nodo saltado; `GameEngine.skipRouteNode` + aviso `onRouteNodeSkipped`; confirmación en `MainActivity` ("Saltar nodo pendiente", salta el pendiente más alto) y línea de ruta con `· saltados S`; host 34 comprobaciones nuevas (`RouteEscapeHostTest`), total 644, 0 fallos. Con esto la 004 queda cerrada en host; pendiente solo la verificación en calle (un pendiente real exige el volcado POCO de la 005).
- 004 slice 4 (2026-11-10): `RouteProgress` (posicion/resueltos[], re-enganche solo atrás 120 m, anti-skip) con persistencia en `progress_<rom_key>.json`; host 47 comprobaciones nuevas, total 604, 0 fallos. `map_id = grupo * 256 + mapa` sigue provisional (una sola función, `RouteValidator.mapIdOf`) pendiente del volcado POCO (005). Dispositivo pendiente de sesión de calle en POCO (criterios §7.5 y §7.6).
- 004 slice 3 (2026-11-10): `RouteValidator` mide R3 en modo lectura (llegada/consumo/destino por fix GPS, cero escrituras); host 36 comprobaciones, 0 fallos. Sin destino declarado la señal 3 es N-A (hoy ningún nodo tiene destino). Dispositivo pendiente de sesión de calle en POCO.
- 004 radio (2026-11-08): recorte de geometría a la unión de círculos, poda del acumulador a 1 km, corredor 150/120 en cada actualización y seed sin fix usando el ancla. POCO: 180 nodos (2 POI, máx. 249,4 m), raster de 159 nodos (antes 1290).
- 004 mapa (2026-11-08): rejilla de 63×139 celdas de 8 m (504×1.112 m) en `OsmRasterGrid`, con buffer GL reutilizado. POCO: 619→676 celdas pintadas (antes 13), 605 de calle, 12 de amenity, 1 de comercio, 70 de nodo de ruta (antes 3) y 59,7 fps.
- Criterio §7.8 (POI real → Punto de Restauración) pendiente de prueba en calle.
- 005 gating: bloqueado por el dump POCO (slice 5c, `SRAM_FLAG_MAP`).
- 016 arquitectura base genérica: spec APROBADA 2026-11-09, slices 1-4 en el árbol (estado genérico + corredor diagonal); ya no bloquea 004 (3-5) ni 009 (3).
- 017 mapa real y avatar propio: spec APROBADA 2026-11-10 (decisión de Miguel: "Mapa normal + sprite propio"). Slice 1 hecho en host (rama `017-slice-1`): avatar propio de Miguel en el mapa (12 cuadros 32x56, chico/chica, frente/espalda/lado, caminata por movimiento); sprite ROM retirado del mapa. Host 167 comprobaciones nuevas, total 457, 0 fallos. Slice 2 hecho en host (rama `017-slice-2`): capa de tiles OSM (descarga + caché 7 días + atribución, rejilla 3x3, una sola capa base: tiles o raster, nunca ambas). Host 93 comprobaciones nuevas (`TileMathHostTest`), total 550, 0 fallos. Slice 3 SUPERSEDED 2026-11-10 por la 018 (decisión de Miguel: sepultar el pixel art para siempre; el mapa pasa a ser ilustrado, sin nombres). Pendiente: build en PC + verificar en POCO (avatar; la verificación de tiles del Slice 2 queda sustituida por la de la 018).
- 018 mapa ilustrado: spec APROBADA 2026-11-10 (decisión de Miguel: pixel art sepultado para siempre; mapa estilo pergamino como el turístico de Xalapa, sin nombres de calles ni etiquetas). Slice 1 hecho en host (rama `018-slice-1`): pintor ilustrado (`IllustratedMap` + `IllustratedMapRenderer`, escena en metros, ear clipping, calles 7 m, iconos por kind, brújula sin texto) + sepultura con `git rm` de `GBMapRenderer`, `OsmRasterGrid`, `OsmTileManager`, `OsmTileLayer`, `TileMath` y sus host tests. Host 84 comprobaciones nuevas (`IllustratedMapHostTest`), total 552, 0 fallos (604 − 93 TileMath − 43 RasterGrid + 84). Cero referencias a las clases sepultadas en `app/src`. Atribución OSM siempre visible. Pendiente: build en PC + verificar en POCO (pergamino, calles/parques/agua, iconos sin texto, avatar, nodos; sin red, mismo mapa desde la caché; sin datos, pergamino). OJO GitHub: el conector no puede borrar archivos; los 7 viejos seguirán listados en origin como código muerto hasta que Miguel los borre en su PC con `git rm`.

**Defectos de campo (Task 28, caminata 2026-11-06)**
- B. Notificaciones del sistema sobre la UI → modo inmersivo estable.
- C. Sprite del entrenador cortado/dividido → el camino ROM quedó retirado en 017 slice 1 (avatar propio de Miguel, 167 checks host); pendiente verificar en POCO que el avatar camina sin dividirse.
- D. Movimiento a saltos por drift GPS → `WalkFilter` (015 B4).
- E. Salto de mapa y recarga de tiles → caché por celda; lo corrige 004 slice 2.
- F. Bloque verde oscuro al inicio → fallback sin datos OSM + carga en frío.
- G. Repetir la caminata con log en vivo para cerrar el acta.

**Sesión lun 14 dic 06:00 — integración del slice 5 sobre la pila del encargo (esta sesión).**
- Auditoría de la pila abierta (16 PR): el ítem 1 del encargo (controles automáticos, PR #19, base slice 3) NO estaba en la ascendencia de la cabeza del encargo (PR #28, vía #17 → #20 → #25 → #26 → #27 → #28). Fusionar la pila tal cual dejaba el combate en GPS Real sin controles o pedía un rebase a ciegas en MainActivity.
- Integración hecha en rama nueva sobre `encargo/6-transicion-encuentro-apilada` @ `5d2f2ae`: cherry-pick de `ef34398` (PR #19) con conflicto resuelto a mano en MainActivity (se conserva la histéresis por frame del ítem 6 y el modo manual blindado del slice 4; el encuentro salvaje marca BATTLE + refresca joystick y luego `showView(viewContract().onWildEncounter())`; `onEmulatorStateChanged` refresca controles sin forzar `applyViewMode`) y en `run-java.sh` (ambas suites: ModeContract + ControlsPolicy). `ControlsPolicy.java` + su host test entran tal cual; botón Desatorar se oculta durante el evento.
- Host verificado en esta VM (JDK 17 + g++): Java 1001 comprobaciones, 0 fallos (`ControlsPolicyHostTest` 13, `ModeContractHostTest` 50); C++ 369 comprobaciones, 0 fallos. `assembleDebug` NO verificable aquí (sin SDK/android.jar): falta build en PC + gate POCO (combate en GPS Real elegible sin forzar Sofá; al terminar, el joystick se oculta solo; sin parpadeo al entrar en batalla).
- Limitación honesta sin cambio: el diálogo con NPC no tiene estado propio en el motor, así que no dispara controles todavía.
- Fila de fusión corregida: #14 → #15 → #16 → #17 → #20 → #25 → #26 → #27 → #28 → esta integración (el PR #19 queda superseded por ella; no fusionarlo aparte). Viejos #8 → #9 → #11 → #12 y #10/#18 (docs) siguen aparte. Pendientes: volcado 005 (criterios 6/8), gates 9/10/11/4/7, gate 009 ruta 29, borrar rama vacía `019-slice-3-safemode`. `map_id` sigue provisional.

**Sesion mie 16 dic 06:00 - leyenda "GPS apagado" con permisos: causa y correccion.**
- Miguel instalo la punta de la pila (PR #29) en el POCO el 15 dic noche: arranque sin crash, cache OSM reutilizada y guardado/reanudacion sin intro verificados por el, incluido reinicio del POCO. Pendientes de esa prueba: combate en Modo Sofa con controles automaticos, menu unico y caminata en calle con GPS Real.
- La leyenda "GPS apagado" bajo techo NO era el techo: `LocationService.onCreate()` crea su propio `ControlModeManager` y `startTracking()` pone `gpsEnabled` en ese objeto huerfano; `MainActivity` lo reemplaza por el de `GameEngine`, que nace en `false` y nadie lo actualizaba. CAMBIAR MODO devolvia siempre `BLOCKED_NO_PROVIDER` con permiso y proveedor activos.
- Correccion en `LocationService.java`: al inyectar el manager real se le empuja el estado actual del proveedor (o se arranca el rastreo si aun no corre); un fix real pone `gpsEnabled=true`; al reemplazar el `GeofenceManager` se re-adjunta el listener de geovalla (antes quedaba pegado al huerfano de `onCreate`).
- Host verificado en esta VM (JDK 17): Java 1001 comprobaciones, 0 fallos (sin test nuevo: la correccion es cableado Android, no logica pura). `assembleDebug` NO verificable aqui: falta build en PC + prueba en POCO (CAMBIAR MODO entra en GPS Real sin leyenda falsa; en calle, pasos y avatar avanzan).
- Fila de fusion sin cambio, con esta correccion apilada sobre el PR #29. Re-resolucion de conflictos encargada a Takamura el 15 dic: no fusionar a ciegas. Criterios 6/8 y volcado 005 pendientes; `map_id` sigue provisional.

**Alcance**
- Solo Motor Retro de 8 bits. GBA (ARM7TDMI) diferido, con spec y carpeta propias.
- Post-game §8 congelado: no es MVP (`memory/archivo/POSTGAME.md`).

## Últimos 5 cambios
1. Lote 3 - Comentarios cosméticos completos
2. Lote 2 - BLE genérico (AccessoryGattService)
3. Lote 6b - tools/ limpio, evidence.md sin metadatos ROM
4. Lote 6 - Repo limpio, ROMs fuera en C:\Dev\gps-quest-96-private\
5. Lote 1 - Strings visibles genéricos

## Enlaces
- Bitácora histórica: memory/archivo/bitacora-historico.md
- Auditorías: memory/archivo/auditorias-historico.md
- Estado detallado: memory/archivo/estado_actual-2026-11.md
- Tablero: memory/archivo/tasks-2026-11.md
- Specs: specs/
