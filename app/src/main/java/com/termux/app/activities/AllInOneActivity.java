package com.termux.app.activities;

import android.Manifest;
import android.app.Activity;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.content.pm.PackageManager;
import android.graphics.Color;
import android.hardware.Sensor;
import android.hardware.SensorManager;
import android.location.Location;
import android.location.LocationListener;
import android.location.LocationManager;
import android.net.wifi.WifiInfo;
import android.net.wifi.WifiManager;
import android.os.BatteryManager;
import android.os.Build;
import android.os.Bundle;
import android.provider.MediaStore;
import android.view.View;
import android.widget.Button;
import android.widget.LinearLayout;
import android.widget.TextView;
import android.widget.Toast;

import androidx.annotation.NonNull;
import androidx.core.app.ActivityCompat;
import androidx.core.app.NotificationCompat;
import androidx.core.content.ContextCompat;

import com.termux.R;
import com.termux.app.services.ShizukuService;
import com.termux.app.views.BatteryHistoryView;
import com.termux.shared.termux.TermuxConstants;

import java.io.File;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.TimeUnit;

/**
 * Pantalla All in One: batería, temperatura, ubicación, sensores, Wi-Fi,
 * botones para IAs y carga del sistema con rish.
 */
public class AllInOneActivity extends Activity {

    private static final String NOTIFICATION_CHANNEL_ID = "all_in_one";
    private static final int NOTIFICATION_ID = 1001;
    private static final int BATTERY_LOW_THRESHOLD = 20;
    private static final int REQUEST_LOCATION_PERMISSION = 2001;
    private static final int REQUEST_CAMERA_PERMISSION = 2002;
    private static final int REQUEST_IMAGE_CAPTURE = 1002;

    private ShizukuService shizukuService;
    private TextView batteryLevelText;
    private TextView temperatureText;
    private TextView locationText;
    private TextView sensorsText;
    private TextView wifiText;
    private TextView systemLoadText;
    private LinearLayout systemLoadCard;
    private LinearLayout apiWarningCard;
    private BatteryHistoryView batteryHistoryGraph;
    private Button startAiButton;
    private Button stopAiButton;
    private Button batteryWarningButton;
    private Button takePhotoButton;
    private Button installApiButton;
    private TextView shizukuRequiredText;

    private BroadcastReceiver batteryReceiver;
    private boolean batteryWarningEnabled;
    private boolean lowBatteryNotified;
    private LocationManager locationManager;
    private LocationListener locationListener;
    private SensorManager sensorManager;
    private WifiManager wifiManager;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_all_in_one);

        shizukuService = new ShizukuService(this);

        batteryLevelText = findViewById(R.id.battery_level_text);
        temperatureText = findViewById(R.id.temperature_text);
        locationText = findViewById(R.id.location_text);
        sensorsText = findViewById(R.id.sensors_text);
        wifiText = findViewById(R.id.wifi_text);
        systemLoadText = findViewById(R.id.system_load_text);
        systemLoadCard = findViewById(R.id.system_load_card);
        apiWarningCard = findViewById(R.id.api_warning_card);
        batteryHistoryGraph = findViewById(R.id.battery_history_graph);
        startAiButton = findViewById(R.id.start_ai_button);
        stopAiButton = findViewById(R.id.stop_ai_button);
        batteryWarningButton = findViewById(R.id.battery_warning_button);
        takePhotoButton = findViewById(R.id.take_photo_button);
        installApiButton = findViewById(R.id.install_api_button);
        shizukuRequiredText = findViewById(R.id.shizuku_required_text);

        startAiButton.setOnClickListener(v -> runSaludCommand("--start", "Iniciando servidores IA..."));
        stopAiButton.setOnClickListener(v -> runSaludCommand("--stop", "Deteniendo servidores IA..."));
        batteryWarningButton.setOnClickListener(v -> toggleBatteryWarning());
        takePhotoButton.setOnClickListener(v -> takePhotoAndNotify());
        installApiButton.setOnClickListener(v -> openTermuxApiPlayStore());

        initBatteryMonitor();
        initLocation();
        initSensors();
        initWifi();
        initBatteryHistoryGraph();
        checkTermuxApiSpartan117x();
        updateShizukuCard();
    }

    @Override
    protected void onResume() {
        super.onResume();
        updateBatteryAndTemperature();
        startLocationUpdatesIfPermitted();
        updateWifi();
        checkTermuxApiSpartan117x();
        shizukuService.checkShizukuStatus();
        updateShizukuCard();
    }

    @Override
    protected void onPause() {
        super.onPause();
        if (locationManager != null && locationListener != null) {
            try {
                locationManager.removeUpdates(locationListener);
            } catch (SecurityException ignored) {
            }
        }
    }

    @Override
    protected void onDestroy() {
        if (batteryReceiver != null) {
            try {
                unregisterReceiver(batteryReceiver);
            } catch (IllegalArgumentException ignored) {
            }
            batteryReceiver = null;
        }
        super.onDestroy();
    }

    private void initBatteryMonitor() {
        batteryReceiver = new BroadcastReceiver() {
            @Override
            public void onReceive(Context context, Intent intent) {
                applyBatteryIntent(intent);
            }
        };
        registerReceiver(batteryReceiver, new IntentFilter(Intent.ACTION_BATTERY_CHANGED));
    }

    private void updateBatteryAndTemperature() {
        Intent batteryStatus = registerReceiver(null, new IntentFilter(Intent.ACTION_BATTERY_CHANGED));
        if (batteryStatus != null) {
            applyBatteryIntent(batteryStatus);
        }
    }

    private void applyBatteryIntent(Intent intent) {
        if (intent.hasExtra(BatteryManager.EXTRA_LEVEL)) {
            int level = intent.getIntExtra(BatteryManager.EXTRA_LEVEL, -1);
            int scale = intent.getIntExtra(BatteryManager.EXTRA_SCALE, -1);
            if (level >= 0 && scale > 0) {
                int percent = level * 100 / scale;
                batteryLevelText.setText(percent + "%");
                if (percent <= 20) {
                    batteryLevelText.setTextColor(Color.RED);
                } else if (percent <= 50) {
                    batteryLevelText.setTextColor(Color.parseColor("#F57C00"));
                } else {
                    batteryLevelText.setTextColor(Color.parseColor("#2E7D32"));
                }

                if (batteryWarningEnabled && percent <= BATTERY_LOW_THRESHOLD && !lowBatteryNotified) {
                    lowBatteryNotified = true;
                    sendLowBatteryNotification();
                } else if (percent > BATTERY_LOW_THRESHOLD) {
                    lowBatteryNotified = false;
                }
                BatteryHistoryView.recordSample(this, percent);
                if (batteryHistoryGraph != null) {
                    batteryHistoryGraph.loadBatteryHistory(this);
                }
            }
        }

        int tempTenths = intent.getIntExtra(BatteryManager.EXTRA_TEMPERATURE, -1);
        if (tempTenths > 0) {
            float tempCelsius = tempTenths / 10.0f;
            temperatureText.setText(String.format(Locale.getDefault(), "Temperatura: %.1f °C", tempCelsius));
        }
    }

    private void initBatteryHistoryGraph() {
        if (batteryHistoryGraph != null) {
            batteryHistoryGraph.loadBatteryHistory(this);
        }
    }

    private void initLocation() {
        locationManager = (LocationManager) getSystemService(Context.LOCATION_SERVICE);
        locationListener = new LocationListener() {
            @Override
            public void onLocationChanged(@NonNull Location location) {
                updateLocation(location);
            }

            @Override
            public void onStatusChanged(String provider, int status, Bundle extras) {}

            @Override
            public void onProviderEnabled(@NonNull String provider) {}

            @Override
            public void onProviderDisabled(@NonNull String provider) {
                locationText.setText("Ubicación deshabilitada");
            }
        };

        if (ContextCompat.checkSelfPermission(this, Manifest.permission.ACCESS_FINE_LOCATION) != PackageManager.PERMISSION_GRANTED
            && ContextCompat.checkSelfPermission(this, Manifest.permission.ACCESS_COARSE_LOCATION) != PackageManager.PERMISSION_GRANTED) {
            locationText.setText("Permiso de ubicación requerido");
            ActivityCompat.requestPermissions(this,
                new String[]{Manifest.permission.ACCESS_FINE_LOCATION, Manifest.permission.ACCESS_COARSE_LOCATION},
                REQUEST_LOCATION_PERMISSION);
            return;
        }

        startLocationUpdatesIfPermitted();
    }

    private void startLocationUpdatesIfPermitted() {
        if (locationManager == null || locationListener == null) return;

        boolean hasFine = ContextCompat.checkSelfPermission(this, Manifest.permission.ACCESS_FINE_LOCATION) == PackageManager.PERMISSION_GRANTED;
        boolean hasCoarse = ContextCompat.checkSelfPermission(this, Manifest.permission.ACCESS_COARSE_LOCATION) == PackageManager.PERMISSION_GRANTED;
        if (!hasFine && !hasCoarse) {
            locationText.setText("Permiso de ubicación no concedido");
            return;
        }

        try {
            Location lastLocation = null;
            if (Build.VERSION.SDK_INT >= 31 && locationManager.isProviderEnabled("fused")) {
                lastLocation = locationManager.getLastKnownLocation("fused");
            }
            if (lastLocation == null) {
                lastLocation = locationManager.getLastKnownLocation(LocationManager.GPS_PROVIDER);
            }
            if (lastLocation == null) {
                lastLocation = locationManager.getLastKnownLocation(LocationManager.NETWORK_PROVIDER);
            }
            if (lastLocation != null) {
                locationText.setText(String.format(Locale.getDefault(), "Lat: %.4f, Lon: %.4f (última conocida)",
                    lastLocation.getLatitude(), lastLocation.getLongitude()));
            } else {
                locationText.setText("Solicitando ubicación...");
            }

            if (Build.VERSION.SDK_INT >= 31 && locationManager.isProviderEnabled("fused")) {
                locationManager.requestLocationUpdates("fused", 2000L, 0f, locationListener);
            }
            if (locationManager.isProviderEnabled(LocationManager.NETWORK_PROVIDER)) {
                locationManager.requestLocationUpdates(LocationManager.NETWORK_PROVIDER, 2000L, 0f, locationListener);
            }
            if (locationManager.isProviderEnabled(LocationManager.GPS_PROVIDER)) {
                locationManager.requestLocationUpdates(LocationManager.GPS_PROVIDER, 2000L, 0f, locationListener);
            }
        } catch (SecurityException e) {
            locationText.setText("Permiso de ubicación no concedido");
        }
    }

    private void updateLocation(Location location) {
        if (location != null) {
            locationText.setText(String.format(Locale.getDefault(), "Lat: %.4f, Lon: %.4f (en vivo)",
                location.getLatitude(), location.getLongitude()));
        }
    }

    private void initSensors() {
        sensorManager = (SensorManager) getSystemService(Context.SENSOR_SERVICE);
        if (sensorManager == null) {
            sensorsText.setText("Sensores no disponibles");
            return;
        }
        List<Sensor> sensors = sensorManager.getSensorList(Sensor.TYPE_ALL);
        StringBuilder sb = new StringBuilder();
        int limit = Math.min(sensors.size(), 10);
        for (int i = 0; i < limit; i++) {
            sb.append("- ").append(sensors.get(i).getName()).append("\n");
        }
        if (sensors.size() > limit) {
            sb.append("... (+").append(sensors.size() - limit).append(" más)");
        }
        sensorsText.setText(sb.toString().trim());
    }

    private void initWifi() {
        wifiManager = (WifiManager) getApplicationContext().getSystemService(Context.WIFI_SERVICE);
    }

    private void updateWifi() {
        if (wifiManager == null) {
            wifiText.setText("Wi-Fi no disponible");
            return;
        }
        try {
            int state = wifiManager.getWifiState();
            String stateText;
            switch (state) {
                case WifiManager.WIFI_STATE_ENABLED:
                    stateText = "Activado";
                    break;
                case WifiManager.WIFI_STATE_ENABLING:
                    stateText = "Activando";
                    break;
                case WifiManager.WIFI_STATE_DISABLED:
                    stateText = "Desactivado";
                    break;
                case WifiManager.WIFI_STATE_DISABLING:
                    stateText = "Desactivando";
                    break;
                default:
                    stateText = "Desconocido";
                    break;
            }

            WifiInfo wifiInfo = wifiManager.getConnectionInfo();
            if (state == WifiManager.WIFI_STATE_ENABLED
                && wifiInfo != null
                && wifiInfo.getNetworkId() != -1
                && wifiInfo.getSupplicantState() == android.net.wifi.SupplicantState.COMPLETED) {
                String ssid = wifiInfo.getSSID() != null
                    ? wifiInfo.getSSID().replace("\"", "")
                    : "<desconocido>";
                wifiText.setText("SSID: " + ssid + " (Conectado)");
            } else {
                wifiText.setText("Wi-Fi: No conectado (" + stateText + ")");
            }
        } catch (Exception e) {
            wifiText.setText("Error al obtener Wi-Fi");
        }
    }

    private void checkTermuxApiSpartan117x() {
        boolean apiAppInstalled = false;
        try {
            getPackageManager().getPackageInfo(
                TermuxConstants.TERMUX_API_SPARTAN117X.TERMUX_API_SPARTAN117X_PACKAGE_NAME, 0);
            apiAppInstalled = true;
        } catch (PackageManager.NameNotFoundException ignored) {
        }

        File saludCmd = new File(TermuxConstants.TERMUX_BIN_PREFIX_DIR_PATH,
            TermuxConstants.TERMUX_API_SPARTAN117X.CMD_SALUD);
        boolean saludAvailable = saludCmd.exists();

        apiWarningCard.setVisibility((apiAppInstalled || saludAvailable) ? View.GONE : View.VISIBLE);
    }

    private void openTermuxApiPlayStore() {
        try {
            Intent intent = new Intent(Intent.ACTION_VIEW,
                android.net.Uri.parse(TermuxConstants.TERMUX_API_FDROID_PACKAGE_URL));
            startActivity(intent);
        } catch (Exception e) {
            Toast.makeText(this, "No se pudo abrir el enlace de Termux:API", Toast.LENGTH_SHORT).show();
        }
    }

    private void runSaludCommand(String arg, String statusMsg) {
        File saludCmd = new File(TermuxConstants.TERMUX_BIN_PREFIX_DIR_PATH,
            TermuxConstants.TERMUX_API_SPARTAN117X.CMD_SALUD);
        File fallbackScript = new File(TermuxConstants.TERMUX_HOME_DIR_PATH,
            "--start".equals(arg) ? "arrancar-ias.sh" : "parar-ias.sh");

        final String[] execCmd;
        final String label;
        if (saludCmd.exists() && saludCmd.canExecute()) {
            execCmd = new String[]{saludCmd.getAbsolutePath(), arg};
            label = "termux-salud " + arg;
        } else if (fallbackScript.exists()) {
            execCmd = new String[]{TermuxConstants.TERMUX_BIN_PREFIX_DIR_PATH + "/bash", fallbackScript.getAbsolutePath()};
            label = fallbackScript.getName();
        } else {
            Toast.makeText(this, "Ni termux-salud ni " + fallbackScript.getName() + " están instalados", Toast.LENGTH_SHORT).show();
            return;
        }

        Toast.makeText(this, statusMsg, Toast.LENGTH_SHORT).show();
        new Thread(() -> {
            Process process = null;
            boolean ok = false;
            try {
                ProcessBuilder pb = new ProcessBuilder(execCmd);
                pb.redirectErrorStream(true);
                Map<String, String> env = pb.environment();
                env.put("PREFIX", TermuxConstants.TERMUX_PREFIX_DIR_PATH);
                env.put("HOME", TermuxConstants.TERMUX_HOME_DIR_PATH);
                env.put("TMPDIR", TermuxConstants.TERMUX_TMP_PREFIX_DIR_PATH);
                env.put("PATH", TermuxConstants.TERMUX_BIN_PREFIX_DIR_PATH + ":/system/bin:/system/xbin");
                env.put("LD_LIBRARY_PATH", TermuxConstants.TERMUX_PREFIX_DIR_PATH + "/lib");

                process = pb.start();
                ok = process.waitFor(10, TimeUnit.SECONDS) && process.exitValue() == 0;
            } catch (Exception ignored) {
            } finally {
                if (process != null) {
                    process.destroy();
                }
            }
            final boolean success = ok;
            runOnUiThread(() -> Toast.makeText(AllInOneActivity.this,
                success ? "Ejecutado: " + label : "Error ejecutando " + label,
                Toast.LENGTH_SHORT).show());
        }).start();
    }

    private void toggleBatteryWarning() {
        batteryWarningEnabled = !batteryWarningEnabled;
        lowBatteryNotified = false;
        if (batteryWarningEnabled) {
            batteryWarningButton.setText("Aviso batería 20%: ON");
        } else {
            batteryWarningButton.setText("Aviso batería 20%: OFF");
        }
    }

    private void takePhotoAndNotify() {
        if (ContextCompat.checkSelfPermission(this, Manifest.permission.CAMERA) != PackageManager.PERMISSION_GRANTED) {
            ActivityCompat.requestPermissions(this,
                new String[]{Manifest.permission.CAMERA},
                REQUEST_CAMERA_PERMISSION);
            return;
        }
        launchCamera();
    }

    private void launchCamera() {
        Intent takePictureIntent = new Intent(MediaStore.ACTION_IMAGE_CAPTURE);
        if (takePictureIntent.resolveActivity(getPackageManager()) != null) {
            startActivityForResult(takePictureIntent, REQUEST_IMAGE_CAPTURE);
        } else {
            Toast.makeText(this, "No hay aplicación de cámara disponible", Toast.LENGTH_SHORT).show();
        }
    }

    @Override
    public void onRequestPermissionsResult(int requestCode, @NonNull String[] permissions, @NonNull int[] grantResults) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults);
        if (requestCode == REQUEST_LOCATION_PERMISSION) {
            startLocationUpdatesIfPermitted();
        } else if (requestCode == REQUEST_CAMERA_PERMISSION) {
            if (grantResults.length > 0 && grantResults[0] == PackageManager.PERMISSION_GRANTED) {
                launchCamera();
            } else {
                Toast.makeText(this, "Permiso de cámara denegado", Toast.LENGTH_SHORT).show();
            }
        }
    }

    @Override
    protected void onActivityResult(int requestCode, int resultCode, Intent data) {
        super.onActivityResult(requestCode, resultCode, data);
        if (requestCode == REQUEST_IMAGE_CAPTURE && resultCode == RESULT_OK) {
            sendPhotoNotification();
        }
    }

    private void ensureNotificationChannel(NotificationManager notificationManager) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            NotificationChannel channel = new NotificationChannel(
                NOTIFICATION_CHANNEL_ID,
                "All in One",
                NotificationManager.IMPORTANCE_HIGH);
            notificationManager.createNotificationChannel(channel);
        }
    }

    private void sendLowBatteryNotification() {
        NotificationManager notificationManager = (NotificationManager) getSystemService(Context.NOTIFICATION_SERVICE);
        if (notificationManager == null) return;

        ensureNotificationChannel(notificationManager);

        NotificationCompat.Builder builder = new NotificationCompat.Builder(this, NOTIFICATION_CHANNEL_ID)
            .setContentTitle("Batería baja")
            .setContentText("La batería está al 20% o menos.")
            .setSmallIcon(android.R.drawable.ic_lock_idle_low_battery)
            .setPriority(NotificationCompat.PRIORITY_HIGH)
            .setAutoCancel(true);
        notificationManager.notify(NOTIFICATION_ID, builder.build());
    }

    private void sendPhotoNotification() {
        NotificationManager notificationManager = (NotificationManager) getSystemService(Context.NOTIFICATION_SERVICE);
        if (notificationManager == null) return;

        ensureNotificationChannel(notificationManager);

        NotificationCompat.Builder builder = new NotificationCompat.Builder(this, NOTIFICATION_CHANNEL_ID)
            .setContentTitle("Foto tomada")
            .setContentText("La foto ha sido tomada y notificada.")
            .setSmallIcon(android.R.drawable.ic_menu_camera)
            .setPriority(NotificationCompat.PRIORITY_HIGH)
            .setAutoCancel(true);
        notificationManager.notify(NOTIFICATION_ID + 1, builder.build());
    }

    private void updateShizukuCard() {
        if (shizukuService.isShizukuServerRunning()) {
            systemLoadCard.setVisibility(View.VISIBLE);
            shizukuRequiredText.setVisibility(View.GONE);
            updateSystemLoad();
        } else {
            systemLoadCard.setVisibility(View.GONE);
            shizukuRequiredText.setVisibility(View.VISIBLE);
        }
    }

    private void updateSystemLoad() {
        if (!shizukuService.isShizukuServerRunning()) return;

        if (!shizukuService.isShizukuPermissionGranted()) {
            systemLoadText.setText("Shizuku activo. Concede el permiso en Ajustes > Shizuku.");
            return;
        }

        systemLoadText.setText("Cargando métricas con rish...");
        new Thread(() -> {
            String loadAvg = shizukuService.getLoadAverage();
            String cpuInfo = shizukuService.getCpuInfo();

            StringBuilder sb = new StringBuilder();
            if (loadAvg != null && !loadAvg.trim().isEmpty()) {
                sb.append("Load: ").append(loadAvg.trim()).append("\n");
            }
            if (cpuInfo != null) {
                String[] lines = cpuInfo.split("\n");
                int count = 0;
                for (String line : lines) {
                    if (line.contains("CPU usage") || line.contains("Total:") || line.contains("user") ||
                        line.contains("system") || line.contains("idle") || line.contains("iowait")) {
                        sb.append(line).append("\n");
                        count++;
                        if (count >= 12) break;
                    }
                }
            }
            final String text = sb.length() > 0 ? sb.toString().trim() : "Sin datos de carga del sistema.";
            runOnUiThread(() -> systemLoadText.setText(text));
        }).start();
    }
}
