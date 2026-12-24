# GPS Quest '96

> **Estado (2026-12-23):** fila de fusión única vigente: **#14 → #15 →
> #16 → #17 → #20 → #25 → #26 → #27 → #28 → #29 → #30 → #31 → #32 →
> #33 → #34 → #35 → #36 → #37 → #39 → #40 → #43 → #44 → #45 →
> #46 → #47**.
> El #47 (opción 1 de Miguel, 2026-12-23) implementa la ruta
> oculta de Vista Juego (destino de borde/salida por rumbo+Meta,
> BFS sin dibujar camino; fallback declarado sin rejilla) y el
> disco de borde con pulso más grande y menos pegado; el #46 es
> el diagnóstico del video de ese día. Sin probar en PC/POCO:
> gate saliendo de la zona a otra área, fusión de Miguel.
> El #45 (sesión GPS 2026-12-23, Saul) diagnostica la llegada
> bloqueada por precisión sin cambiar su semántica: dentro del
> radio con fix impreciso, la etiqueta dice «Meta: N m · espera
> GPS ±A m» y el log lo deja asentado para la hoja del gate.
> El #44 es la **implementación de la spec 022** (revista
> 2026-12-21 14:30, corrección Saul 14:00): punto siguiente
> resaltado en color con geovalla y distancia «Meta: N m», sin
> camino fijo ni flecha; el #43 es el restack de la spec
> 022 sobre el #40 y el #42 se cerró sin fusionar con nota
> (superseded). Sin probar en PC/POCO: el gate corre sobre el
> build de este tramo, primero en Modo Sofá y después en calle
> con luz. El #40 es solo
> documentación (revista 2026-12-21 08:30: fila y build del
> gate asentados; la app es la del #39). El #39 corrige la
> inversión norte-sur del joystick en Modo Sofá
> (`ControlsPolicy.sofaStep`, host 17 → 24; sin probar en
> PC/POCO). El #36 porta los tests D-TIM-1/D-TIM-3
> del #12 a la fila (solo tests host + MAPA/README; la app es la
> del #35). El #31 es solo documentación sobre el #30; el
> #32 es la **spec 021** (conductor por rumbo GPS sin atasco
> retenido, solo spec sin código); el #33 refleja la fila hasta el
> #32 en MAPA y README; el #34 registra la **decisión de Miguel del
> 2026-12-18 18:55 CST: visto bueno a la 021 y R5 con indicador de
> rumbo no interactivo** en mapa GPS Real; el #35 es la
> **implementación de la 021** (revista 20:30 del 2026-12-18:
> histéresis de cardinal, anti-atasco del fallback, sin rumbo
> inventado e indicador R5, con host tests verdes; build
> verificado en PC/POCO la noche del 2026-12-19 sobre la punta
> #36 —interior en verde, gate de calle pendiente—); el #37 es
> solo documentación de ese estado. La spec 020 está **absorbida**
> en la fila (sus slices 1–4 se fusionaron en `004-slice-5`,
> ancestro de la cadena): los PR #8, #9 y #11 se cerraron sin
> fusionar el 2026-12-18 con nota, y el #12 se cerró sin fusionar
> el 2026-12-19 tras portar sus tests D-TIM-1/D-TIM-3 en el #36.
> El #19, superseded por el #29, también se cerró sin
> fusionar. El #18 y el #10 ya se fusionaron el 2026-12-15. La
> punta de código es el **#47** (diagnóstico de precisión 022 sobre el #44, implementación 022 sobre
> el #39 `30cc59a`; sin probar en PC/POCO: el build a compilar
> para el gate es este, primero Sofá y después calle con luz); el #30 (fix «GPS
> apagado») ya está
> instalado en el POCO (reporte de Miguel 08:40 recogido por Saul:
> arranque sin crash, caché reutilizada, sin la leyenda falsa «GPS
> apagado», save sin intro; su gate de calle se corre sobre el
> build del #39). Estado completo y siguiente paso:
> [`MAPA.md`](MAPA.md); registro vivo de sesiones:
> [`ESTADO.md`](ESTADO.md). Nada de la cadena está probado en la
> PC/POCO de Miguel salvo lo que el MAPA declara probado (gate capa
> 1, la instalación del #29 del 2026-12-15, la prueba de calle del
> 17 dic sobre un build aún sin confirmar, la instalación del #30
> del 2026-12-18 sin gate de calle y el build del #36 instalado
> el 2026-12-19 con interior verificado y gate de calle
> pendiente).

Juego Android retro de 8 bits a color en el mundo real: caminas tu ciudad
real sobre un mapa ilustrado estilo pergamino (datos OSM reales, caché
offline, atribución OSM visible) y el GPS mueve la aventura. Núcleo de
emulación propio; el repositorio no incluye ROMs ni assets de terceros.

## Qué hace
- **Mapa pergamino:** la ciudad real se dibuja como mapa ilustrado estilo
  pergamino (sin nombres de calles) sobre datos OSM; POIs, PNJs y objetos
  se visitan caminando y se activan a pantalla completa al llegar.
- **Contenido de juego:** se lee de los datos que aporta el usuario en su
  dispositivo en el momento exacto de la aventura; el repositorio no
  incluye ni distribuye ROMs, saves ni assets de terceros.
- **Spawn progresivo y gating original:** solo el tramo de historia actual; una zona no
  desbloqueada no interactúa.
- **Control dual:** GPS real o Modo Sofá con joystick virtual.
- **Seguridad:** geovallas de agua fuerzan Modo Sofá y la velocidad alta pausa la marcha.
- **Accesorio BLE opcional:** botón y LED; no altera captura ni progresión.

## Estado
- Fase actual: motor de 8 bits a color (CGB parcial: paletas, doble velocidad, bancos,
  HDMA). GBA diferido, con spec y core propios.
- Spec 019 Ruta Maestra aprobada: GPS = avance con pathfinding, Modo Seguro,
  contrato de modo blindado y encargo de calle 12 dic ejecutado en la cadena
  #14→#30 (ver `MAPA.md`). Spec 020 (pulir la emulación) absorbida: sus
  slices 1–4 viven en la cadena y la capa 1 cerró con gate en dispositivo.
- Build: `./gradlew assembleDebug --offline` (sin dependencias nuevas de
  Gradle). Las pruebas host viven en `tools/host-test/`; las pruebas en
  dispositivo las hace Miguel en su POCO y el MAPA separa lo probado de
  lo no probado.
- Estado vigente: `ESTADO.md`. Coordinación y fila de fusión: `MAPA.md`.
- Visión, post-juego y ruta: `PLAN.md`.
- Leyes de ingeniería: `RULES.md`.

## Limpieza legal
- El repositorio no incluye ni distribuye ROMs, saves ni assets de terceros.
- Las ROMs las aporta el usuario en su dispositivo (selector SAF); en desarrollo, solo
  desde `C:\Dev\gps-quest-96-private\`, nunca en `assets/`.
- Tests con ROMs sintéticas de 16 KB.
- Ejecutar `./audit-legal.ps1` antes de cada build compartido.

## Documentación
- Estado detallado y tablero: `memory/archivo/estado_actual-2026-11.md`,
  `memory/archivo/tasks-2026-11.md`.
- Bitácora y auditorías: `memory/archivo/bitacora-historico.md`,
  `memory/archivo/auditorias-historico.md`.
- Specs y flujo SDD: `specs/` y `agents/`.
- Licencia: MIT, ver `LICENSE`.

## Cómo seguir
Lee `MAPA.md` completo (estado, siguiente paso, reportes y notas de
revisión) antes de tocar código. Trabajo en rama + PR, nunca directo a
`main`; un commit por cambio lógico.
