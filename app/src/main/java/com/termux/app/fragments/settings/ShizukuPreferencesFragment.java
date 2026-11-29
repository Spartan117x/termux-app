package com.termux.app.fragments.settings;

import android.content.Context;
import android.content.pm.PackageManager;
import android.os.Bundle;
import android.widget.Toast;

import androidx.annotation.NonNull;
import androidx.preference.Preference;
import androidx.preference.PreferenceFragmentCompat;

import com.termux.R;
import com.termux.app.services.ShizukuService;

import rikka.shizuku.Shizuku;

/**
 * Fragmento de preferencias para gestionar Shizuku.
 * Muestra el estado del servidor y permiso, y permite solicitar el permiso
 * e iniciar/detener el servidor.
 */
public class ShizukuPreferencesFragment extends PreferenceFragmentCompat {

    private static final int SHIZUKU_PERMISSION_REQUEST_CODE = 1170;

    private ShizukuService shizukuService;

    private final Shizuku.OnRequestPermissionResultListener permissionResultListener =
        (requestCode, grantResult) -> {
            if (requestCode == SHIZUKU_PERMISSION_REQUEST_CODE) {
                if (shizukuService != null) {
                    shizukuService.checkShizukuStatus();
                    updateShizukuStatus();
                }
            }
        };

    @Override
    public void onAttach(@NonNull Context context) {
        super.onAttach(context);
        shizukuService = new ShizukuService(context);
    }

    @Override
    public void onCreatePreferences(Bundle savedInstanceState, String rootKey) {
        setPreferencesFromResource(R.xml.shizuku_preferences, rootKey);
        Shizuku.addRequestPermissionResultListener(permissionResultListener);
        updateShizukuStatus();
    }

    @Override
    public void onDestroy() {
        Shizuku.removeRequestPermissionResultListener(permissionResultListener);
        super.onDestroy();
    }

    @Override
    public void onResume() {
        super.onResume();
        if (shizukuService != null) {
            shizukuService.checkShizukuStatus();
            updateShizukuStatus();
        }
    }

    private void updateShizukuStatus() {
        if (shizukuService == null) return;

        Preference serverStatusPref = findPreference("shizuku_server_status");
        Preference permissionStatusPref = findPreference("shizuku_permission_status");
        Preference requestPermissionButton = findPreference("shizuku_request_permission");
        Preference startServerButton = findPreference("shizuku_start_server");
        Preference stopServerButton = findPreference("shizuku_stop_server");
        Preference rishStatusPref = findPreference("shizuku_rish_status");

        if (serverStatusPref != null) {
            if (!shizukuService.isShizukuInstalled()) {
                serverStatusPref.setSummary(R.string.shizuku_status_server_not_installed);
            } else if (shizukuService.isShizukuServerRunning()) {
                serverStatusPref.setSummary(R.string.shizuku_status_server_running);
            } else {
                serverStatusPref.setSummary(R.string.shizuku_status_server_stopped);
            }
        }

        if (permissionStatusPref != null) {
            if (shizukuService.isShizukuPermissionGranted()) {
                permissionStatusPref.setSummary(R.string.shizuku_status_permission_granted);
            } else {
                permissionStatusPref.setSummary(R.string.shizuku_status_permission_not_granted);
            }
        }

        if (requestPermissionButton != null) {
            requestPermissionButton.setOnPreferenceClickListener(preference -> {
                if (!shizukuService.isShizukuInstalled()) {
                    Toast.makeText(getContext(), "Shizuku no está instalado. Abriendo descarga...", Toast.LENGTH_LONG).show();
                }
                shizukuService.requestPermission(SHIZUKU_PERMISSION_REQUEST_CODE);
                return true;
            });
        }

        if (startServerButton != null) {
            startServerButton.setOnPreferenceClickListener(preference -> {
                if (!shizukuService.isShizukuInstalled()) {
                    Toast.makeText(getContext(), "Instala la app Shizuku primero.", Toast.LENGTH_LONG).show();
                } else if (!shizukuService.isShizukuServerRunning()) {
                    Toast.makeText(getContext(), "Abriendo Shizuku: activa el servidor con Depuración inalámbrica.", Toast.LENGTH_LONG).show();
                }
                shizukuService.startShizukuServer();
                updateShizukuStatus();
                return true;
            });
        }

        if (stopServerButton != null) {
            stopServerButton.setOnPreferenceClickListener(preference -> {
                shizukuService.stopShizukuServer();
                updateShizukuStatus();
                return true;
            });
        }

        if (rishStatusPref != null) {
            if (shizukuService.isShizukuServerRunning() && shizukuService.isRishAvailable()) {
                rishStatusPref.setSummary(R.string.shizuku_rish_available);
            } else {
                rishStatusPref.setSummary(R.string.shizuku_rish_unavailable);
            }
        }
    }
}
