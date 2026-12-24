package com.gpsquest96.gps;

import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.Service;
import android.content.Context;
import android.content.Intent;
import android.location.Location;
import android.location.LocationListener;
import android.location.LocationManager;
import android.os.Binder;
import android.os.Build;
import android.os.Bundle;
import android.os.IBinder;
import android.util.Log;

import androidx.core.app.NotificationCompat;

import com.gpsquest96.emulator.ControlModeManager;

/**
 * Servicio GPS en primer plano (STACK.md + RULES.md Â§2, Â§3).
 * API 19+ (KitKat) compatible, bajo consumo: 5s / 5m.
 */
public class LocationService extends Service implements LocationListener {

    private static final String TAG = "LocationService";
    private static final String CHANNEL_ID = "GPS_Quest_96_Location";
    private static final int NOTIFICATION_ID = 1;

    private static final long MIN_TIME_MS = 5000L;
    private static final float MIN_DISTANCE_M = 5.0f;
    // 7 km/h -> m/s (velocidad caminata humana, RULES Â§3)
    private static final float WALK_SPEED_MAX_MS = 7.0f / 3.6f;

    private LocationManager locationManager;
    private GeofenceManager geofenceManager;
    private ControlModeManager controlModeManager;
    private int[] eventFlags = new int[256];

    private volatile Location lastLocation;
    private volatile boolean walkingActive = false;

    @Override
    public void onCreate() {
        super.onCreate();
        createNotificationChannel();
        try {
            startForeground(NOTIFICATION_ID, buildNotification());
        } catch (Throwable t) {
            // Android 14: FGS tipo location sin permiso â†’ SecurityException.
            Log.e(TAG, "startForeground rechazado (sin permiso de ubicación)", t);
            stopSelf();
            return;
        }
        if (geofenceManager == null) geofenceManager = new GeofenceManager();
        if (controlModeManager == null) controlModeManager = new ControlModeManager();
        attachGeofenceListener();
        startTracking();
    }

    @Override
    public int onStartCommand(Intent intent, int flags, int startId) {
        if (locationManager == null) startTracking();
        return START_STICKY;
    }

    @Override
    public void onDestroy() {
        stopTracking();
        lastLocation = null;
        walkingActive = false;
        super.onDestroy();
    }

    private final IBinder binder = new LocalBinder();

    public class LocalBinder extends Binder {
        public LocationService getService() {
            return LocationService.this;
        }
    }

    @Override
    public IBinder onBind(Intent intent) { return binder; }

    // ---- InyecciÃ³n desde GameEngine/MainActivity (modular, sin singleton cruzado) ----
    public void setGeofenceManager(GeofenceManager mgr) {
        if (mgr != this.geofenceManager) geofenceListenerAttached = false;
        this.geofenceManager = mgr;
        attachGeofenceListener();
    }

    public void setControlModeManager(ControlModeManager mgr) {
        this.controlModeManager = mgr;
        attachGeofenceListener();
        // Sesion 16 dic 2026: onCreate() crea un ControlModeManager
        // propio y startTracking() pone gpsEnabled en ESE objeto.
        // MainActivity lo reemplaza por el de GameEngine, que nace con
        // gpsEnabled=false y nadie lo actualizaba: CAMBIAR MODO siempre
        // decia "GPS apagado" aunque hubiera permiso y proveedor.
        // Al inyectar el manager real hay que empujarle el estado
        // actual del proveedor (o arrancar el rastreo si aun no corre).
        if (mgr != null) {
            if (locationManager == null) {
                startTracking();
            } else {
                try {
                    mgr.setGpsEnabled(locationManager.isProviderEnabled(
                            LocationManager.GPS_PROVIDER));
                } catch (SecurityException e) {
                    mgr.setGpsEnabled(false);
                }
            }
        }
    }

    public void setEventFlags(int[] flags) {
        this.eventFlags = flags != null ? flags : new int[256];
    }

    public Location getLastLocation() { return lastLocation; }
    public boolean isWalkingActive() { return walkingActive; }

    // ---- GPS ----
    private void startTracking() {
        locationManager = (LocationManager) getSystemService(Context.LOCATION_SERVICE);
        if (locationManager == null) {
            Log.e(TAG, "LocationManager no disponible");
            return;
        }
        try {
            boolean providerOn =
                    locationManager.isProviderEnabled(LocationManager.GPS_PROVIDER);
            // Registrar SIEMPRE: si el proveedor está apagado al
            // arrancar y no hay listener, onProviderEnabled nunca
            // puede reactivar el rastreo (diagnóstico calle 12 dic).
            locationManager.requestLocationUpdates(
                    LocationManager.GPS_PROVIDER, MIN_TIME_MS, MIN_DISTANCE_M, this);
            // Encargo calle 12 dic: gpsEnabled = proveedor activo +
            // permiso concedido. La velocidad ya no veta el modo.
            if (controlModeManager != null) controlModeManager.setGpsEnabled(providerOn);
            if (!providerOn) {
                Log.w(TAG, "GPS_PROVIDER deshabilitado; listener registrado");
            }
            Log.i(TAG, "Rastreo GPS iniciado (5s/5m)");
        } catch (SecurityException e) {
            Log.e(TAG, "Sin permiso LOCATION, rastreo no iniciado", e);
            if (controlModeManager != null) controlModeManager.setGpsEnabled(false);
        }
    }

    private void stopTracking() {
        if (locationManager != null) {
            try {
                locationManager.removeUpdates(this);
            } catch (SecurityException e) {
                Log.w(TAG, "removeUpdates sin permiso", e);
            }
            locationManager = null;
        }
        walkingActive = false;
    }

    // ---- LocationListener ----
    @Override
    public void onLocationChanged(Location location) {
        if (location == null) return;
        float speedMs = derivedSpeedMs(location);
        lastLocation = location;

        // 1. Geovallas Â§2 + Â§4
        if (geofenceManager != null) {
            geofenceManager.updatePlayerLocation(location, eventFlags);
        }

        // 2. Filtro podometro §3: solo caminata < 7 km/h. Encargo
        // calle 12 dic: si el proveedor no trae velocidad, se deriva
        // de dos fixes consecutivos (distancia/tiempo); la misma
        // senal alimenta el podometro y ya no veta el modo GPS Real.
        boolean walking = !(speedMs >= WALK_SPEED_MAX_MS);
        walkingActive = walking;
        if (controlModeManager != null) {
            // Un fix real prueba proveedor + permiso: gpsEnabled no
            // puede seguir en false despues de esto (16 dic 2026).
            controlModeManager.setGpsEnabled(true);
            controlModeManager.setWalkingSpeed(walking);
            // Spec 004, slice 3: el fix lleva su precision para marcar
            // lecturas dudosas por fix impreciso.
            controlModeManager.setRealLocation(location.getLatitude(),
                    location.getLongitude(), location.getAccuracy());
        }
    }

    /**
     * Velocidad del fix en m/s: la del proveedor si la trae; si no,
     * derivada del fix anterior (distancia/tiempo). Sin fix anterior
     * devuelve 0 (se asume caminata hasta tener con que medir).
     */
    private float derivedSpeedMs(Location location) {
        if (location.hasSpeed()) return location.getSpeed();
        Location prev = lastLocation;
        if (prev == null || prev == location) return 0f;
        long dtMs = location.getTime() - prev.getTime();
        if (dtMs <= 0) return 0f;
        float distM = prev.distanceTo(location);
        return distM / (dtMs / 1000f);
    }

    @Override
    public void onStatusChanged(String provider, int status, Bundle extras) { }

    @Override
    public void onProviderEnabled(String provider) {
        if (LocationManager.GPS_PROVIDER.equals(provider)) startTracking();
    }

    @Override
    public void onProviderDisabled(String provider) {
        if (LocationManager.GPS_PROVIDER.equals(provider) && controlModeManager != null) {
            controlModeManager.setGpsEnabled(false);
        }
    }

    // ---- Geovalla -> Modo SofÃ¡ Â§2 ----
    private boolean geofenceListenerAttached = false;

    private void attachGeofenceListener() {
        if (geofenceManager == null || controlModeManager == null) return;
        if (geofenceListenerAttached) return;
        geofenceListenerAttached = true;
        // addGeofenceListener, no set: GameEngine ya reenvÃ­a el evento al HUD;
        // setGeofenceListener borraba esa cadena y dejaba mudo al HUD.
        geofenceManager.addGeofenceListener(new GeofenceManager.GeofenceListener() {
            @Override
            public void onNearWater(boolean nearWater) {
                controlModeManager.setGpsNearWater(nearWater);
            }
            @Override
            public void onEnterBlockedZone(GeofenceManager.StoryZone zone) { }
            @Override
            public void onExitBlockedZone() { }
        });
    }

    // ---- Foreground (API 19 seguro) ----
    private void createNotificationChannel() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            NotificationChannel channel = new NotificationChannel(
                    CHANNEL_ID, "Servicio de Ubicación", NotificationManager.IMPORTANCE_LOW);
            NotificationManager manager =
                    (NotificationManager) getSystemService(Context.NOTIFICATION_SERVICE);
            if (manager != null) manager.createNotificationChannel(channel);
        }
    }

    private Notification buildNotification() {
        return new NotificationCompat.Builder(this, CHANNEL_ID)
                .setContentTitle("GPS Quest '96")
                .setContentText("Rastreador de mapa activo (Mundo Real)")
                .setSmallIcon(android.R.drawable.ic_menu_mylocation)
                .setOngoing(true)
                .build();
    }
}

