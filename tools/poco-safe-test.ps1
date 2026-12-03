# Backup / restore seguro del directorio privado de GPS Quest '96 en el POCO.
#
# `connectedDebugAndroidTest` DESINSTALA la app al terminar y borra
# /data/data/com.gpsquest96 (ROMs, saves, OSM, rutas y prefs). Este script
# respalda ANTES de correr los tests y restaura DESPUES, para no perder datos.
#
# Uso:
#   powershell -ExecutionPolicy Bypass -File tools\poco-safe-test.ps1 backup
#   powershell -ExecutionPolicy Bypass -File tools\poco-safe-test.ps1 restore
#   powershell -ExecutionPolicy Bypass -File tools\poco-safe-test.ps1 safe-test
#
# Requisitos: adb en PATH o SDK de Android en la ruta estandar, POCO conectado.
param(
    [ValidateSet('backup', 'restore', 'safe-test')]
    [string]$Action = 'backup',
    [string]$Device = 'XWWSAY4LAAPZHIA6'
)

$ErrorActionPreference = 'Stop'

$root = Resolve-Path (Join-Path $PSScriptRoot '..')
$pkg = 'com.gpsquest96'
$backupDir = Join-Path $root '.poco-backup'
$filesTar = Join-Path $backupDir 'files.tar'
$prefsTar = Join-Path $backupDir 'shared_prefs.tar'
$metaFile = Join-Path $backupDir 'meta.txt'
$apk = Join-Path $root 'app\build\outputs\apk\debug\app-debug.apk'

$adb = 'C:\Users\Miguel Caballero\AppData\Local\Android\Sdk\platform-tools\adb.exe'
if (-not (Test-Path $adb)) { $adb = 'adb' }

function Assert-Device {
    $state = & $adb -s $Device get-state 2>&1
    if ($LASTEXITCODE -ne 0 -or "$state".Trim() -ne 'device') {
        throw "Dispositivo $Device no disponible (estado: $state)."
    }
}

function Invoke-Backup {
    Assert-Device
    New-Item -ItemType Directory -Force -Path $backupDir | Out-Null

    # Tar por streaming: run-as no puede escribir en /data/local/tmp, pero si
    # puede leer su propio directorio y volcarlo a stdout.
    $cmdFiles = "`"$adb`" -s $Device exec-out run-as $pkg sh -c `"cd files && tar cf - .`" > `"$filesTar`""
    cmd /c $cmdFiles
    if ($LASTEXITCODE -ne 0 -or -not (Test-Path $filesTar) -or (Get-Item $filesTar).Length -lt 1024) {
        throw "No se pudo respaldar files/ (tar vacio o fallo de adb)."
    }

    $cmdPrefs = "`"$adb`" -s $Device exec-out run-as $pkg sh -c `"cd shared_prefs && tar cf - .`" > `"$prefsTar`""
    cmd /c $cmdPrefs
    if ($LASTEXITCODE -ne 0 -or -not (Test-Path $prefsTar)) {
        Write-Warning "No se pudieron respaldar shared_prefs/ (la app puede no haber creado prefs aun)."
    }

    $listing = & tar -tf $filesTar 2>&1
    if (-not ($listing | Select-String -SimpleMatch './roms/')) {
        throw "El respaldo no contiene ./roms/: se aborta para no dar falsa seguridad."
    }

    $version = (& $adb -s $Device shell dumpsys package $pkg 2>&1 |
        Select-String -Pattern 'versionName=' | Select-Object -First 1).Line
    @(
        "fecha=$(Get-Date -Format 'yyyy-MM-dd HH:mm:ss')",
        "device=$Device",
        "package=$pkg",
        "version=$version",
        "files_bytes=$((Get-Item $filesTar).Length)",
        "roms=$(($listing | Select-String -SimpleMatch '/roms/').Count)"
    ) | Set-Content -Path $metaFile -Encoding UTF8

    Write-Output "BACKUP OK -> $backupDir"
    Write-Output "  files.tar       $((Get-Item $filesTar).Length) B"
    if (Test-Path $prefsTar) {
        Write-Output "  shared_prefs.tar $((Get-Item $prefsTar).Length) B"
    }
}

function Invoke-Restore {
    Assert-Device
    if (-not (Test-Path $filesTar)) {
        throw "No existe $filesTar. Ejecuta primero: poco-safe-test.ps1 backup"
    }
    if (-not (Test-Path $apk)) {
        throw "No existe $apk. Compila antes: gradlew assembleDebug --offline"
    }

    & $adb -s $Device install -r $apk | Out-Host
    if ($LASTEXITCODE -ne 0) { throw "Fallo al instalar el APK debug." }

    & $adb -s $Device shell am force-stop $pkg | Out-Null
    & $adb -s $Device push $filesTar /data/local/tmp/gpsq-files.tar | Out-Host
    & $adb -s $Device shell "run-as $pkg mkdir -p files" | Out-Null
    & $adb -s $Device shell "run-as $pkg sh -c 'cd files && tar xf /data/local/tmp/gpsq-files.tar'" | Out-Host
    if ($LASTEXITCODE -ne 0) { throw "Fallo al restaurar files/." }

    if (Test-Path $prefsTar) {
        & $adb -s $Device push $prefsTar /data/local/tmp/gpsq-prefs.tar | Out-Host
        & $adb -s $Device shell "run-as $pkg mkdir -p shared_prefs" | Out-Null
        & $adb -s $Device shell "run-as $pkg sh -c 'cd shared_prefs && tar xf /data/local/tmp/gpsq-prefs.tar'" | Out-Host
    }

    # Permisos que la app necesita para arrancar sin dialogos en la sesion de prueba.
    $perms = @(
        'android.permission.ACCESS_FINE_LOCATION',
        'android.permission.ACCESS_COARSE_LOCATION',
        'android.permission.ACCESS_BACKGROUND_LOCATION',
        'android.permission.POST_NOTIFICATIONS',
        'android.permission.ACTIVITY_RECOGNITION',
        'android.permission.BLUETOOTH_SCAN',
        'android.permission.BLUETOOTH_CONNECT'
    )
    foreach ($p in $perms) { & $adb -s $Device shell pm grant $pkg $p 2>&1 | Out-Null }

    & $adb -s $Device shell "run-as $pkg ls -l files/roms" 2>&1 | Out-Host
    Write-Output "RESTORE OK"
}

switch ($Action) {
    'backup'    { Invoke-Backup }
    'restore'   { Invoke-Restore }
    'safe-test' {
        Invoke-Backup
        $testFailed = $false
        try {
            & (Join-Path $root 'gradlew.bat') connectedDebugAndroidTest --offline --console=plain
            if ($LASTEXITCODE -ne 0) { $testFailed = $true }
        } catch {
            $testFailed = $true
        } finally {
            # connectedDebugAndroidTest desinstala: restaurar SIEMPRE.
            Invoke-Restore
        }
        if ($testFailed) { throw "Los tests instrumentados fallaron (los datos ya se restauraron)." }
        Write-Output "SAFE TEST OK (datos restaurados)"
    }
}
