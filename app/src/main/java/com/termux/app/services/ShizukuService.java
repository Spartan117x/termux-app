package com.termux.app.services;

import android.content.Context;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.net.LocalServerSocket;
import android.net.LocalSocket;
import android.net.Uri;
import android.os.Process;
import android.util.Log;

import com.termux.shared.termux.TermuxConstants;

import java.io.BufferedReader;
import java.io.DataInputStream;
import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.io.OutputStream;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.charset.StandardCharsets;
import java.util.concurrent.TimeUnit;

import rikka.shizuku.Shizuku;
import rikka.shizuku.ShizukuRemoteProcess;

/**
 * Servicio para gestionar Shizuku y ejecutar comandos rish (uid 2000).
 */
public class ShizukuService {

    private static final String TAG = "ShizukuService";
    private static final String RISH_SOCKET_NAME = "com.termux.rish";
    private static final String SHIZUKU_RELEASES_URL = "https://github.com/RikkaApps/Shizuku/releases";

    private static volatile LocalServerSocket bridgeServerSocket;
    private static volatile Thread bridgeThread;

    private final Context context;
    private boolean shizukuInstalled;
    private boolean shizukuPermissionGranted;
    private boolean shizukuServerRunning;

    public ShizukuService(Context context) {
        this.context = context.getApplicationContext();
        checkShizukuStatus();
    }

    /**
     * Verifica el estado de Shizuku: si está instalado, si el servidor está activo y si tiene permiso.
     */
    public void checkShizukuStatus() {
        shizukuInstalled = checkShizukuInstalled();
        shizukuServerRunning = checkShizukuServerRunning();
        shizukuPermissionGranted = shizukuServerRunning && checkShizukuPermissionGranted();
    }

    private boolean checkShizukuInstalled() {
        try {
            context.getPackageManager().getPackageInfo(TermuxConstants.SHIZUKU.SHIZUKU_PACKAGE_NAME, 0);
            return true;
        } catch (PackageManager.NameNotFoundException e) {
            return false;
        }
    }

    private boolean checkShizukuServerRunning() {
        try {
            return Shizuku.pingBinder();
        } catch (Throwable t) {
            return false;
        }
    }

    private boolean checkShizukuPermissionGranted() {
        try {
            if (!Shizuku.pingBinder()) return false;
            return Shizuku.checkSelfPermission() == PackageManager.PERMISSION_GRANTED;
        } catch (Throwable t) {
            return false;
        }
    }

    public boolean isShizukuInstalled() {
        return shizukuInstalled;
    }

    public boolean isShizukuPermissionGranted() {
        return shizukuPermissionGranted;
    }

    public boolean isShizukuServerRunning() {
        return shizukuServerRunning;
    }

    /**
     * Verifica si el comando rish está instalado en $PREFIX/bin/rish.
     */
    public boolean isRishAvailable() {
        File rishFile = new File(TermuxConstants.TERMUX_BIN_PREFIX_DIR_PATH, TermuxConstants.SHIZUKU.RISH_COMMAND);
        return rishFile.exists() && rishFile.canExecute();
    }

    /**
     * Garantiza que $PREFIX/tmp exista y que $PREFIX/bin/rish esté instalado con permiso de ejecución.
     */
    public static void ensurePrefixTools(Context context) {
        try {
            File tmpDir = new File(TermuxConstants.TERMUX_TMP_PREFIX_DIR_PATH);
            if (!tmpDir.exists()) {
                tmpDir.mkdirs();
            }

            File binDir = new File(TermuxConstants.TERMUX_BIN_PREFIX_DIR_PATH);
            if (!binDir.exists()) {
                return;
            }

            File rishScript = new File(binDir, TermuxConstants.SHIZUKU.RISH_COMMAND);
            String scriptContent = "#!" + TermuxConstants.TERMUX_BIN_PREFIX_DIR_PATH + "/bash\n" +
                "unset LD_LIBRARY_PATH\n" +
                "APK_PATH=$(/system/bin/pm path com.termux | /system/bin/sed 's/^package://')\n" +
                "exec /system/bin/app_process -Djava.class.path=\"$APK_PATH\" / com.termux.app.services.RishCli \"$@\"\n";

            byte[] desired = scriptContent.getBytes(StandardCharsets.UTF_8);
            byte[] existing = null;
            if (rishScript.exists() && rishScript.length() == desired.length) {
                existing = new byte[(int) rishScript.length()];
                try (java.io.FileInputStream fis = new java.io.FileInputStream(rishScript)) {
                    int read = fis.read(existing);
                    if (read != existing.length) existing = null;
                }
            }
            if (existing == null || !java.util.Arrays.equals(existing, desired)) {
                try (FileOutputStream fos = new FileOutputStream(rishScript)) {
                    fos.write(desired);
                }
            }
            rishScript.setExecutable(true, false);
        } catch (Exception e) {
            Log.w(TAG, "No se pudo instalar rish en $PREFIX/bin: " + e.getMessage());
        }
    }

    /**
     * Inicia el servidor de socket local para que el comando rish de la terminal ejecute vía Shizuku.
     */
    public static synchronized void startRishBridge(Context context) {
        ensurePrefixTools(context);
        if (bridgeThread != null && bridgeThread.isAlive()) {
            return;
        }

        final int myUid = Process.myUid();
        bridgeThread = new Thread(() -> {
            try (LocalServerSocket server = new LocalServerSocket(RISH_SOCKET_NAME)) {
                bridgeServerSocket = server;
                while (!Thread.currentThread().isInterrupted()) {
                    try {
                        LocalSocket client = server.accept();
                        new Thread(() -> handleRishClient(client, myUid), "rish-client-handler").start();
                    } catch (IOException e) {
                        if (Thread.currentThread().isInterrupted() || bridgeServerSocket == null) {
                            break;
                        }
                    }
                }
            } catch (IOException e) {
                Log.w(TAG, "No se pudo iniciar puente rish: " + e.getMessage());
            } finally {
                bridgeServerSocket = null;
            }
        }, "rish-bridge");
        bridgeThread.setDaemon(true);
        bridgeThread.start();
    }

    public static synchronized void stopRishBridge() {
        if (bridgeThread != null) {
            bridgeThread.interrupt();
            bridgeThread = null;
        }
        if (bridgeServerSocket != null) {
            try {
                bridgeServerSocket.close();
            } catch (IOException ignored) {
            }
            bridgeServerSocket = null;
        }
    }

    private static void handleRishClient(LocalSocket client, int myUid) {
        ShizukuRemoteProcess remote = null;
        try (LocalSocket sock = client;
             DataInputStream in = new DataInputStream(sock.getInputStream());
             OutputStream out = sock.getOutputStream()) {

            if (sock.getPeerCredentials().getUid() != myUid) {
                return;
            }

            byte[] lenBytes = new byte[4];
            in.readFully(lenBytes);
            int cmdLen = ByteBuffer.wrap(lenBytes).order(ByteOrder.LITTLE_ENDIAN).getInt();
            if (cmdLen <= 0 || cmdLen > 16384) {
                return;
            }

            byte[] cmdBytes = new byte[cmdLen];
            in.readFully(cmdBytes);
            String command = new String(cmdBytes, StandardCharsets.UTF_8);

            if (!Shizuku.pingBinder()) {
                out.write("rish: el servidor de Shizuku no está en ejecución.\n".getBytes(StandardCharsets.UTF_8));
                return;
            }
            if (Shizuku.checkSelfPermission() != PackageManager.PERMISSION_GRANTED) {
                out.write("rish: permiso de Shizuku no concedido. Ve a Ajustes > Shizuku.\n".getBytes(StandardCharsets.UTF_8));
                return;
            }

            remote = Shizuku.newProcess(new String[]{"/system/bin/sh", "-c", command}, null, null);
            final InputStream errStream = remote.getErrorStream();
            Thread errThread = new Thread(() -> {
                byte[] buf = new byte[1024];
                try {
                    int n;
                    while ((n = errStream.read(buf)) > 0) {
                        synchronized (out) {
                            out.write(buf, 0, n);
                        }
                    }
                } catch (IOException ignored) {
                }
            });
            errThread.start();

            InputStream stdStream = remote.getInputStream();
            byte[] buf = new byte[4096];
            int n;
            while ((n = stdStream.read(buf)) > 0) {
                synchronized (out) {
                    out.write(buf, 0, n);
                }
            }
            errThread.join(1000);
            remote.waitFor();
        } catch (Throwable t) {
            Log.w(TAG, "Error en cliente rish: " + t.getMessage());
        } finally {
            if (remote != null) {
                remote.destroy();
            }
        }
    }

    /**
     * Solicita el permiso de Shizuku mediante la API oficial si el servidor está activo,
     * o abre Shizuku si no lo está.
     */
    public void requestPermission(int requestCode) {
        checkShizukuStatus();
        if (shizukuServerRunning && !shizukuPermissionGranted) {
            try {
                if (!Shizuku.isPreV11()) {
                    Shizuku.requestPermission(requestCode);
                    return;
                }
            } catch (Throwable t) {
                Log.w(TAG, "Error solicitando permiso Shizuku: " + t.getMessage());
            }
        }
        openShizukuApp();
    }

    /**
     * Ejecuta un comando privilegiado (uid 2000) directamente vía Shizuku.
     * Debe llamarse fuera del hilo principal.
     */
    public String executeShizukuCommand(String command, long timeoutMs) {
        checkShizukuStatus();
        if (!shizukuServerRunning || !shizukuPermissionGranted) {
            return null;
        }

        ShizukuRemoteProcess process = null;
        try {
            process = Shizuku.newProcess(new String[]{"/system/bin/sh", "-c", command}, null, null);
            StringBuilder output = new StringBuilder();
            try (BufferedReader reader = new BufferedReader(new InputStreamReader(process.getInputStream()))) {
                String line;
                while ((line = reader.readLine()) != null) {
                    output.append(line).append("\n");
                }
            }
            if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.O) {
                if (!process.waitFor(timeoutMs, TimeUnit.MILLISECONDS)) {
                    process.destroyForcibly();
                    return null;
                }
            } else {
                process.waitFor();
            }
            return output.toString();
        } catch (Throwable t) {
            Log.w(TAG, "Error ejecutando comando Shizuku: " + t.getMessage());
            return null;
        } finally {
            if (process != null) {
                process.destroy();
            }
        }
    }

    public String executeRish(String command) {
        return executeShizukuCommand(command, 10000);
    }

    public String getProcesses() {
        return executeRish("ps -A");
    }

    public String getTopProcesses() {
        return executeRish("top -n 1");
    }

    public String getLoadAverage() {
        return executeRish("cat /proc/loadavg");
    }

    public String getCpuInfo() {
        return executeRish("dumpsys cpuinfo");
    }

    public String getMemoryInfo() {
        return executeRish("dumpsys meminfo");
    }

    public String getBatteryInfo() {
        return executeRish("dumpsys battery");
    }

    public boolean startShizukuServer() {
        openShizukuApp();
        checkShizukuStatus();
        return shizukuServerRunning;
    }

    public boolean stopShizukuServer() {
        openShizukuApp();
        checkShizukuStatus();
        return !shizukuServerRunning;
    }

    /**
     * Abre la app de Shizuku si está instalada, o su página de descarga si no lo está.
     */
    public void openShizukuApp() {
        try {
            if (checkShizukuInstalled()) {
                Intent intent = context.getPackageManager().getLaunchIntentForPackage(
                    TermuxConstants.SHIZUKU.SHIZUKU_PACKAGE_NAME);
                if (intent != null) {
                    intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
                    context.startActivity(intent);
                    return;
                }
            }
            Intent downloadIntent = new Intent(Intent.ACTION_VIEW, Uri.parse(SHIZUKU_RELEASES_URL));
            downloadIntent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
            context.startActivity(downloadIntent);
        } catch (Exception e) {
            Log.w(TAG, "Error abriendo Shizuku: " + e.getMessage());
        }
    }
}
