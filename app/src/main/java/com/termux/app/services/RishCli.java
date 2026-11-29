package com.termux.app.services;

import android.net.LocalSocket;
import android.net.LocalSocketAddress;

import java.io.InputStream;
import java.io.OutputStream;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.charset.StandardCharsets;

/**
 * Cliente CLI para rish ejecutado mediante app_process desde $PREFIX/bin/rish.
 */
public class RishCli {

    private static final String RISH_SOCKET_NAME = "com.termux.rish";

    public static void main(String[] args) {
        String command = buildCommand(args);
        byte[] cmdBytes = command.getBytes(StandardCharsets.UTF_8);

        try (LocalSocket socket = new LocalSocket()) {
            socket.connect(new LocalSocketAddress(RISH_SOCKET_NAME, LocalSocketAddress.Namespace.ABSTRACT));
            OutputStream out = socket.getOutputStream();
            byte[] lenBytes = ByteBuffer.allocate(4).order(ByteOrder.LITTLE_ENDIAN).putInt(cmdBytes.length).array();
            out.write(lenBytes);
            out.write(cmdBytes);
            out.flush();

            InputStream in = socket.getInputStream();
            byte[] buf = new byte[4096];
            int n;
            while ((n = in.read(buf)) > 0) {
                System.out.write(buf, 0, n);
            }
            System.out.flush();
        } catch (Exception e) {
            System.err.println("rish: no se pudo conectar con Terminal Spartan117x (abre la app y verifica Shizuku).");
            System.exit(1);
        }
    }

    private static String buildCommand(String[] args) {
        if (args == null || args.length == 0) {
            return "id";
        }
        int start = 0;
        if ("-c".equals(args[0]) && args.length > 1) {
            start = 1;
        }
        StringBuilder sb = new StringBuilder();
        for (int i = start; i < args.length; i++) {
            if (i > start) sb.append(' ');
            sb.append(args[i]);
        }
        return sb.length() > 0 ? sb.toString() : "id";
    }
}
