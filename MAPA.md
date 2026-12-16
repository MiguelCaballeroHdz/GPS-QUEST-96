# MAPA — GPS Quest '96

## Qué es

Juego Android retro de 8 bits a color en el mundo real: mapa ilustrado estilo
pergamino de Xalapa (sin nombres de calles) sobre datos OSM reales con caché
offline y atribución OSM visible. POI/PNJ/objetos a pie, activación a
pantalla completa al llegar, Modo Sofá con joystick virtual, geovalla,
spawn progresivo, gating y guardado real. Sin tiendas ni compras en el MVP.
Núcleo de emulación propio, **no** mGBA. El pixel art quedó sepultado para
siempre (decisión 2026-11-10).

## Repo

- Público: `MiguelCaballeroHdz/GPS-QUEST-96`
- Copia de Miguel en su PC: `C:\Dev\gps-quest-96`
- Cadena consolidada en la rama `004-slice-5`. No tocar `main` directo.

## Estado actual (2026-12-11)

- Capa 1 (emulación con audio real y colores) cerrada en dispositivo:
  gate POCO 5 min pasado (FPS 59,7–59,8, underruns=0, 0 FATAL/ANR/crash).
- **Spec 019 Ruta Maestra aprobada** (2026-12-06): checkpoints a disco,
  ruta fuera del emulador, GPS = avance con pathfinding, auto-desatorar a
  los 3 s, botón "Desatorar", Modo Seguro.
- Slice 1 pathfinder hecho: PR #14 (BFS, un paso real por dirección, señal
  de atasco a los 3 s, rejilla de colisión). Criterios 6 y 8 bloqueados por
  el volcado POCO de la spec 005.
- Slice 2 auto-desatorar hecho: PR #15 (UnstuckHandler: paso lateral +
  botón "Desatorar", enfriamiento 5 s). Gate POCO 2026-12-09 OK
  (rama `gate/019-slice-2` @ `0102a82` instalada en el POCO; el mapa no se
  puso en blanco con Overpass caído). Criterio 9 (calle: atasco que se
  resuelva solo en ≤3 s + botón sin caminar atrás) pendiente.
- Slice 3 Modo Seguro hecho: PR #16 → `019-slice-2-unstuck`, host verde
  (Java 846, C++ 347, 0 fallos). SafeModeGuard con geometría M8/M9
  (`RoadClass.isMajor`): la ruta no cruza vías mayores ni pone nodos en el
  radio de seguridad; si llegas a una vía mayor el juego se pausa con aviso
  "Espera, camina tranquilo". Gate POCO criterio 10 pendiente.
- Rama `perf/osm-cache-100m` preparada, **no instalada** (instalar encima
  del gate y medir bordes a 100 m después del gate de calle).
- Slice 4 contrato de modo blindado + auditoría de checkpoints hecho en
  host: rama `019-slice-4-modo-blindado` sobre la del slice 3 (PR de esta
  rama, en la fila tras #14, #15 y #16). Modo emulador manual blindado
  (M10) y checkpoints que no se anuncian hasta estar en disco, con
  reintento si guardar falla (M1/M2). Host verde (ver reporte
  2026-12-11). Gates POCO criterios 4, 7 y 11 pendientes.
- `map_id = grupo * 256 + mapa` es **provisional**: nunca presentarlo como
  verificado.

## Candado vigente

EN CURSO: encargo calle 12 dic — segundo agente — 2026-12-13

## Siguiente paso

Revisar y fusionar la cadena de la spec 019 (#14 → #15 → #16 → PR del
slice 4) y correr los gates POCO pendientes (criterios 6, 8, 9, 10 y
11; criterio 4 matando el proceso y criterio 7 retrocediendo). Con la
019 cerrada, lo siguiente del plan es la 005 (bloqueada por el volcado
POCO), la 008/007 y el RTC MBC3, en el orden que decida Miguel.

## Pendientes de Miguel

- Revisar y fusionar PRs (#14, #15, #16; también merges #8 → #9 → #11 → #12).
- Volcado POCO de la spec 005 (desbloquea criterios 6 y 8 del slice 1).
- Gate de calle criterio 9 y gate POCO criterio 10.
- Gates POCO del slice 4: criterio 11 (manual blindado en batalla y
  auto que vuelve al mapa), criterio 4 (matar el proceso y reabrir
  restaura checkpoints) y criterio 7 (retroceder baja `posicion` sin
  tocar `resueltos[]`). Build en PC de la rama del slice 4.
- Borrar la rama vacía `019-slice-3-safemode` (creada por error desde
  main) con un `git push --delete` en su PC.
- Encuentro GPS real ruta 29 (gate 009 sin verificar).

## Reglas propias del proyecto

- Ramas + PRs siempre; nunca directo a `main`.
- Orden de capas: 1) emulación con audio real y colores, 2) mapa legible
  sin la capa verde, 3) sprites, 4) nodos, 5) ruta.
- Build con `--offline`: **sin dependencias nuevas de Gradle**. Cero deps,
  solo HttpURLConnection + org.json.
- Cada ronda de pruebas en POCO termina con hoja de veredicto pasa/falla
  (fps, underruns, canales).
- Las pruebas en dispositivo las hace Miguel; el agente nunca las afirma
  como hechas sin su confirmación.

## Protocolo de relevo (resumen)

1. Leer este MAPA completo, el último reporte y las notas de revisión
   antes de tocar nada.
2. Candado: escribir `EN CURSO: <tarea> — <agente> — <fecha>` antes de
   empezar; si hay candado vigente de otro agente en ese slice, no tocarlo.
3. Rama + PR, un commit por cambio lógico, agrupar operaciones de GitHub.
4. Al cerrar la sesión: actualizar estado/siguiente paso y dejar reporte
   con fecha (hecho / verificado y cómo / pendiente / no probado).
5. Si Miguel no confirma prueba en PC/POCO, seguir con el siguiente slice
   desbloqueado y dejar la verificación como pendiente.
6. **División de trabajo**: el segundo agente ("el primo", otra cuenta)
   escribe el máximo de código en los slices/sprints ya definidos en este
   MAPA, para aprovechar sus tokens al máximo; no redefine arquitectura ni
   alcance sin dejarlo anotado para revisión. El agente principal lleva
   arquitectura, specs, decisiones, revisión de PRs y reportes, memoria y
   coordinación.
7. **Regla del 90%**: el segundo agente revisa su consumo de tokens al
   iniciar la sesión y periódicamente (con su herramienta de estado de
   suscripción). Al llegar al 90% del pool activo: no toma trabajo nuevo,
   lleva lo en curso a un punto seguro (commit en su rama + PR abierto o
   estado limpio documentado, nunca código a medias sin commit), actualiza
   este MAPA y escribe su reporte de sesión completo.
8. **Ciclo de revisión**: Miguel y el agente principal revisan el
   reporte y el PR, y dejan en "Notas de revisión" qué se acepta, qué se
   corrige y cuál es el siguiente encargo. La siguiente sesión del segundo
   agente empieza leyendo esas notas. Miguel fusiona los PRs y prueba en
   su PC y su POCO; ningún agente afirma verificado lo no probado.
9. Verdad cruda, sin humo. Miguel decide entre opciones numeradas; está
   aprendiendo a programar, nunca llamarlo programador.

**Modo automático (2026-12-11):** el segundo agente, al reiniciarse su contador semanal de tokens, arranca leyendo MAPA-GENERAL.md y este MAPA, toma el siguiente encargo de la cola (1) GPS Quest slice 4, 2) El-ingenioso-prompt Sprint 2, 3) FotoVenta tras la prueba POCO del sáb 12 dic y la decisión Tomar/Subir) y trabaja sin esperar orden nueva; al 90% de sus tokens hace cierre seguro, deja reporte completo y se duerme hasta su siguiente reinicio. Aprobaciones y merges siguen siendo de Miguel.

## Reportes de sesión

Formato de cada reporte:

```
### AAAA-MM-DD — <agente>
- Hecho:
- Verificado (y cómo):
- Pendiente:
- No probado:
```

### 2026-12-11 — segundo agente (Takamura)
- Hecho: spec 019 slice 4 completo en la rama
  `019-slice-4-modo-blindado` (sobre `019-slice-3-modo-seguro`, PR en la
  fila tras #14/#15/#16). Contrato de modo (M10): clase pura nueva
  `ViewModeContract` con dos modos explícitos; el emulador manual
  elegido en el engrane queda blindado (ningún cambio de estado ni un
  encuentro cambian la vista; solo el jugador vuelve al mapa y reentra
  en auto), en auto la batalla abre el emulador y al terminar vuelve al
  mapa solo, y las transiciones automáticas ya no pisan la elección
  persistida (antes `applyViewMode` escribía la pref en cada cambio de
  estado: el manual se revertía solo). La elección persiste en
  `view_mode_manual` + `view_ppu_full`; sin elección guardada manda
  auto, porque la pref vieja no es migración fiable (decisión a
  revisar: quien quiera el blindaje lo elige una vez). Auditoría de
  checkpoints (M1/M2): un nodo ya no se anuncia resuelto hasta que su
  checkpoint está en disco; si guardar falla queda pendiente de disco,
  no se evalúa ningún fix encima y se reintenta en el siguiente fix
  (también con la ruta terminada y al cambiar de ruta); la
  restauración al cargar la ruta ya no evalúa fixes anteriores a
  ella; si el archivo principal falta o está corrupto pero el respaldo
  `.bak` es válido se restaura el checkpoint anterior en vez de
  empezar en 0 (decisión a revisar); `updated_at` ahora es la hora de
  cada escritura. Sin dependencias nuevas, sin tocar `updateJoypad()`
  ni el joystick.
- Verificado (y cómo): host Java completo verde con JDK 17
  (`tools/host-test/run-java.sh`): 881 comprobaciones, 0
  fallos, con `ModeContractHostTest` nuevo (35
  comprobaciones: blindaje manual ante todos los estados, transiciones
  auto, restauración de la elección, matar/reabrir restaura
  posicion/resueltos/saltados idénticos, corrupto rechazado con
  motivo, recuperación desde `.bak`). Host C++ verde sin cambios
  (`tools/host-test/run.sh`). Las clases puras nuevas compilan y corren en la suite; `MainActivity`/`GameEngine` no se compilaron contra android.jar de este lado (sin SDK en la VM), así que su compilación queda para el build en PC.
- Pendiente: revisión del agente principal y fusión de la cadena
  #14 → #15 → #16 → PR del slice 4; build en PC; gates POCO criterios
  4, 7 y 11 (y los anteriores 6, 8, 9 y 10); volcado POCO de la 005.
- No probado: nada en la PC ni en el POCO de Miguel. En dispositivo no
  se comprobó que el manual blindado aguante una batalla real ni que
  el auto vuelva al mapa tras ella (criterio 11), ni matar el proceso
  de verdad (criterio 4 en calle), ni retroceder físicamente
  (criterio 7). `assembleDebug` no se corrió de este lado.


## Notas de revisión

Miguel y el agente principal dejan aquí, con fecha, la revisión de cada
reporte/PR del segundo agente. La siguiente sesión del segundo agente
empieza leyendo estas notas antes de tocar código.

Formato de cada nota:

```
### AAAA-MM-DD — Revisado por: <Miguel / agente principal>
- Se acepta:
- A corregir:
- Siguiente encargo:
```

### 2026-12-12 — Revisado por: Miguel + agente principal (Saul)
- Se acepta: slice 4 (PR #17, contrato de modo blindado) queda en la fila de fusión #14→#15→#16→#17. Decisiones de Miguel pendientes en ese PR: sin elección guardada manda modo auto; restauración desde respaldo si el checkpoint se corrompe.
- A corregir / hallazgos de calle (videos POCO 12 dic, ida y regreso, verificados en frames):
  1. **Combate en GPS Real sin controles**: no hay cruceta ni joystick en pantalla; no se pueden elegir opciones de combate ni captura. Regla: todo evento que pida input (combate, diálogo, menú del juego) muestra controles automáticamente; el modo solo decide el movimiento en el mapa.
  2. **CAMBIAR MODO no fuerza Sofá → GPS Real**: etiqueta en "Modo Sofá" ~12 min; "GPS Real" solo al final. El cambio debe ser inmediato y forzable por el usuario.
  3. **Avatar congelado en el rincón + flash "Modo Seguro: no puedes seguir"**: el Modo Seguro (slice 3) congela al personaje en vez de pausar la ruta. Diagnosticar causa (geovalla Sofá, pausa por velocidad, radio de seguridad) antes de corregir.
  4. **Pasos: 0 y Clima: --** en ambos videos: el contador no cuenta.
  5. **Mapa beige por tramos largos**: "respuesta no-JSON de overpass.kumi.systems (4/4), tiles: 379". Caché offline debe cubrir el recorrido; pendiente instalar `perf/osm-cache-100m` tras el gate de calle.
  6. **Parpadeo mapa ↔ juego** al iniciar cada encuentro.
  7. **Menús regados** (arriba izquierda y arriba derecha): unificar en un solo menú. La configuración no debe mostrar la ruta completa de la ROM.
  8. **Save state desde el menú del emulador con reanudación automática** al abrir el juego, sin pasar por la intro cada vez.
- Lo que SÍ funciona (no romper): dos combates reales completos en GPS Real, encuentro a pantalla completa caminando, guardado real, Modo Sofá con joystick, mapa pergamino con POI.
- Siguiente encargo (orden): 1) controles automáticos en combate/eventos; 2) CAMBIAR MODO forzable + Modo Seguro que no congele (diagnóstico primero, en el reporte); 3) pasos/clima; 4) caché de mapa; 5) menú unificado + save state con reanudación; 6) transición de encuentro. Rama + PR por cambio lógico, sin afirmar probado lo no probado en PC/POCO. Criterios 6/8/9/10 y volcado 005 siguen pendientes de Miguel.
