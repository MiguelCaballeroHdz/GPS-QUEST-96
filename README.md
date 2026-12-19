# GPS Quest '96

> **Estado (2026-12-18):** fila de fusión única vigente: **#14 → #15 →
> #16 → #17 → #20 → #25 → #26 → #27 → #28 → #29 → #30 → #31 → #32 →
> #34**. El #31 es solo documentación sobre el #30; el #32 es la
> **spec 021** (conductor por rumbo GPS sin atasco retenido, solo
> spec sin código); el #33 refleja la fila hasta el #32 en MAPA y
> README; el #34 registra la **decisión de Miguel del 2026-12-18
> 18:55 CST: visto bueno a la 021 y R5 con indicador de rumbo no
> interactivo** en mapa GPS Real (la implementación arranca en la
> revista 20:30 del 2026-12-18 como tramo de código nuevo apilado,
> tests host puros primero y gate de calle después; aún no está
> implementada ni probada). La spec 020 está **absorbida** en la fila (sus
> slices 1–4 se fusionaron en `004-slice-5`, ancestro de la cadena):
> los PR #8, #9, #11 y #12 no se fusionan. El #19 queda superseded
> por el #29. El #18 y el #10 ya se fusionaron el 2026-12-15. La
> punta de código sigue siendo el **#30** (fix «GPS apagado»):
> instalada en el POCO el 2026-12-18 (reporte de Miguel 08:40
> recogido por Saul: arranque sin crash, caché reutilizada, sin la
> leyenda falsa «GPS apagado», save sin intro; gate de calle
> pendiente). Estado completo
> y siguiente paso: [`MAPA.md`](MAPA.md); registro vivo de sesiones:
> [`ESTADO.md`](ESTADO.md). Nada de la cadena está probado en la
> PC/POCO de Miguel salvo lo que el MAPA declara probado (gate capa
> 1, la instalación del #29 del 2026-12-15, la prueba de calle del
> 17 dic sobre un build aún sin confirmar y la instalación del #30
> del 2026-12-18 sin gate de calle).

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
