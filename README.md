# GPS Quest '96

> **Estado (2026-12-26):** la fila #14 → #47 ya se fusionó a
> `main` (Miguel, noche del 2026-12-23; `main` en `af11432`,
> 0 PR abiertos al chequeo de esta revista). Ya no hay fila de
> fusión vigente que recitar: lo que vive en `main` es el juego,
> incluida la ruta oculta de Vista Juego del #47 (opción 1 de
> Miguel: destino de borde/salida por rumbo+Meta con BFS sobre la
> rejilla de colisión, sin dibujar camino ni flecha en el mapa de
> ciudad, disco de borde con pulso y fallback declarado sin
> rejilla) y el diagnóstico de llegada del #45.
> Probado: el build del #47 (`99ced7c`) se instaló en el POCO de
> Miguel el 2026-12-23 20:19 sin borrar datos y arrancó sin crash
> (reporte de opencode recogido por Saul: Java 1107/1107, C++
> parcial por Smart App Control). Eso prueba arranque, no el gate.
> **No probado:** salir de la zona atrapada en calle siguiendo la
> ruta oculta sin regresar por sus pasos, ni el disco de borde con
> Meta a más de 1 km; ese gate de calle, con luz y video continuo,
> es el siguiente paso y lo cierra Miguel. Tras el gate, el rumbo
> asentado es el frontend como capa superior sin tocar el núcleo
> (menú simple Jugar/Continuar/savestates/sellos/ajustes,
> onboarding de 3 pasos, HUD limpio, sellos de racha
> 1/2/7/30/90 y estadísticas), con Saul diseñando la experiencia,
> Steve en arte/sellos con encargo cerrado y Takamura
> implementando. Estado completo y siguiente paso:
> [`MAPA.md`](MAPA.md); registro vivo de sesiones:
> [`ESTADO.md`](ESTADO.md).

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
  #14→#47, ya fusionada a `main` (ver `MAPA.md`). Spec 020 (pulir la emulación) absorbida: sus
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
