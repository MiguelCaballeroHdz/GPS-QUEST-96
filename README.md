# GPS Quest '96

> **Estado (2026-12-16):** cadena re-resuelta contra `main` en la revista
> 08:30 del bucle Saul↔Takamura (corrección Saul 08:00). Fila de fusión
> única vigente: **#14 → #15 → #16 → #17 → #20 → #25 → #26 → #27 → #28 →
> #29 → #30**. El #19 queda superseded (no fusionarlo aparte); el #18 y
> el #10 ya se fusionaron el 2026-12-15. La punta es el **#30** (fix
> «GPS apagado»): el rebuild y la prueba en POCO van sobre esa punta, no
> sobre el #29. Estado completo y siguiente paso: [`MAPA.md`](MAPA.md);
> registro vivo de sesiones: [`ESTADO.md`](ESTADO.md). Nada de la cadena
> está probado en la PC/POCO de Miguel salvo lo que el MAPA declara
> probado (gate capa 1 y la instalación del #29 del 2026-12-15).

Emulador retro de 8 bits con geolocalización: los datos de juego que aporta el usuario
son la única fuente de contenido y el GPS sustituye el overworld por un mapa pixel art
de la ciudad real.

## Qué hace
- **Sin contenido propio:** tiles, diálogos, objetos y encuentros se leen de los datos
  del usuario en el momento exacto de la aventura.
- **Mapeo global:** la ciudad real se dibuja opaca en pixel art; POIs, PNJs y objetos se
  visitan caminando.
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
  #14→#30 (ver `MAPA.md`).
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
