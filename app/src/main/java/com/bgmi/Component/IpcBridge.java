package com.bgmi.Component;

import android.net.LocalServerSocket;
import android.net.LocalSocket;
import android.util.Log;

import com.bgmi.DateUtils;
import com.bgmi.BoxApplication;

import java.io.DataInputStream;
import java.io.DataOutputStream;
import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.charset.StandardCharsets;
import java.util.Arrays;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.ThreadFactory;

public class IpcBridge {

    // -------- Inner interface (FrameListener) --------
    public interface FrameListener {
        void onFrame(Object data);
    }

    // -------- Constants --------
    private static final String TAG = "BelieveIPC";
    private static final String SOCKET_NAME = "belive_esp";
    private static final byte FRAME_ESP = 1;
    private static final byte FRAME_SETTINGS = 2;
    private static final byte FRAME_AUTH_REQUEST = 3;
    private static final byte FRAME_AUTH_RESPONSE = 4;

    // -------- Instance fields --------
    private final FrameListener listener;
    private volatile LocalSocket clientSocket;
    private volatile DataOutputStream out;
    private volatile boolean running;
    private volatile EspSettings lastSettings;
    private volatile byte[] lastSentPacket;
    private long lastHeartbeatLogMs;

    private final Object outLock = new Object();
    private final ExecutorService writeExecutor;

    // -------- Constructor --------
    public IpcBridge(FrameListener listener) {
        this.listener = listener;
        // Thread factory for write executor
        this.writeExecutor = Executors.newSingleThreadExecutor(new ThreadFactory() {
            @Override
            public Thread newThread(Runnable r) {
                Thread t = new Thread(r, "BelieveIPC-Write");
                t.setDaemon(true);
                return t;
            }
        });
    }

    // -------- Public methods --------
    public void start() {
        this.running = true;
        Log.i(TAG, "start: opening IPC accept thread on socket " + SOCKET_NAME);
        Thread acceptThread = new Thread(this::acceptLoop, "BelieveIPC-Accept");
        acceptThread.setDaemon(true);
        acceptThread.start();
    }

    public void stop() {
        this.running = false;
        Log.i(TAG, "stop: stopping IPC bridge");
        closeClient();
    }

    /** True while a native library holds the belive_esp client socket. */
    public boolean isClientConnected() {
        return running && clientSocket != null;
    }

    public void sendSettings(EspSettings settings) {
        if (settings == null) return;
        this.lastSettings = settings;
        sendPacket(buildSettingsPacket(settings), true);
    }

    // -------- Internal socket handling --------
    private void acceptLoop() {
        LocalServerSocket serverSocket = null;
        while (running) {
            try {
                serverSocket = new LocalServerSocket(SOCKET_NAME);
                Log.d(TAG, "Waiting for lib connection...");
                while (running) {
                    try {
                        LocalSocket socket = serverSocket.accept();
                        if (!running) {
                            socket.close();
                            break;
                        }
                        Log.i(TAG, "acceptLoop: native side connected");
                        this.clientSocket = socket;
                        synchronized (outLock) {
                            this.out = new DataOutputStream(socket.getOutputStream());
                        }
                        Log.d(TAG, "Lib connected, IPC bridge active");
                        // Send last known settings if any
                        EspSettings last = this.lastSettings;
                        if (last != null) {
                            sendSettings(last);
                        }
                        receiveLoop(socket);
                    } catch (IOException e) {
                        Log.e(TAG, "Accept error: " + e.getMessage());
                        try { Thread.sleep(1000); } catch (InterruptedException ignored) {}
                        break;
                    }
                }
            } catch (IOException e) {
                Log.e(TAG, "Server socket creation error: " + e.getMessage());
                try { Thread.sleep(1000); } catch (InterruptedException ignored) {}
            } finally {
                try { if (serverSocket != null) serverSocket.close(); } catch (IOException ignored) {}
            }
        }
    }

    private void receiveLoop(LocalSocket socket) {
        DataInputStream in = null;
        try {
            in = new DataInputStream(socket.getInputStream());
            Log.d(TAG, "receiveLoop: waiting for native frames");
            while (running) {
                int read = in.read();
                if (read < 0) {
                    Log.w(TAG, "receiveLoop: end of stream from native side");
                    break;
                }
                byte type = (byte) read;
                if (type == FRAME_ESP) {
                    // skip any payload – just heartbeat
                    int avail = in.available();
                    if (avail > 0) in.skipBytes(avail);
                    long now = System.currentTimeMillis();
                    if (lastHeartbeatLogMs == 0 || (now - lastHeartbeatLogMs) >= 3000) {
                        lastHeartbeatLogMs = now;
                        Log.i(TAG, "rx heartbeat - skipping ESP rendering");
                    }
                    if (listener != null) {
                        listener.onFrame(new Object());
                    }
                } else if (type == FRAME_AUTH_REQUEST) {
                    sendAuthResponse();
                } else {
                    Log.w(TAG, "receiveLoop: unexpected frame type=" + read + ", forcing reconnect");
                    break;
                }
            }
        } catch (IOException e) {
            Log.w(TAG, "Lib disconnected: " + e.getMessage());
        } catch (Throwable th) {
            Log.e(TAG, "receiveLoop fatal: " + th.getMessage(), th);
        } finally {
            closeClient();
            if (listener != null) {
                listener.onFrame(new Object());
            }
        }
    }

    private void closeClient() {
        synchronized (outLock) {
            this.out = null;
        }
        this.lastSentPacket = null;
        LocalSocket sock = this.clientSocket;
        if (sock != null) {
            try {
                Log.d(TAG, "closeClient: closing active client socket");
                sock.close();
            } catch (IOException ignored) {}
        }
        this.clientSocket = null;
        Log.d(TAG, "Client closed, waiting for reconnect...");
    }

    // -------- Packet sending --------
    private void sendPacket(byte[] packet, boolean cache) {
        // If caching, check if already sent
        if (cache) {
            synchronized (outLock) {
                if (Arrays.equals(this.lastSentPacket, packet)) {
                    return;
                }
            }
        }
        // Submit write task
        this.writeExecutor.submit(() -> {
            synchronized (outLock) {
                DataOutputStream dos = this.out;
                if (dos == null) return;
                try {
                    dos.write(packet);
                    dos.flush();
                    if (cache) {
                        this.lastSentPacket = packet;
                    }
                } catch (IOException e) {
                    Log.w(TAG, "sendPacket failed: " + e.getMessage());
                    closeClient();
                }
            }
        });
    }

    // -------- Packet builders --------
    private byte[] buildSettingsPacket(EspSettings settings) {
        byte[] packet = new byte[16];
        packet[0] = FRAME_SETTINGS;

        // Bitmask for first byte
        int mask = 0;
        if (settings.isLine()) mask |= 1;
        if (settings.isHealth()) mask |= 2;
        if (settings.isName()) mask |= 4;
        if (settings.isBox()) mask |= 8;
        if (settings.isDistance()) mask |= 16;
        if (settings.isSkeleton()) mask |= 32;
        if (settings.isVehicles()) mask |= 64;
        if (settings.isItems()) mask |= 128;
        packet[1] = (byte) mask;

        // Bitmask for second byte
        int mask2 = 0;
        if (settings.isGrenade()) mask2 |= 1;
        if (settings.isLegitTrack()) mask2 |= 2;
        if (settings.isAimbot()) mask2 |= 4;
        if (settings.isIgnoreBot()) mask2 |= 8;
        if (settings.isIgnoreKnocked()) mask2 |= 16;
        if (settings.isIpadView()) mask2 |= 32;
        packet[2] = (byte) mask2;

        packet[3] = 0; // reserved

        // Write floats (little-endian)
        ByteBuffer buffer = ByteBuffer.wrap(packet, 4, 12).order(ByteOrder.LITTLE_ENDIAN);
        buffer.putFloat(settings.getAimDistance());
        buffer.putFloat(settings.getAimHit());
        buffer.putFloat(0.0f); // reserved

        return packet;
    }

    private void sendAuthResponse() {
        BoxApplication app = BoxApplication.get();
        String msg;
        String expiry;
        if (app == null) {
            msg = "Contact Reseller";
            expiry = ":NOTLOADED";
        } else {
            msg = app.getJniAuthMessage();
            if (msg == null) msg = "Contact Reseller";
            expiry = app.getJniAuthExpiryText();
            if (expiry == null) expiry = ":NOTLOADED";
            if (!":NOTLOADED".equals(expiry) && !"NULL".equals(expiry)) {
                expiry = DateUtils.formatExpiryToIST(expiry);
            }
        }
        boolean active = app != null && app.isJniAuthWindowActive();
        byte[] packet = buildAuthResponsePacket(active, msg, expiry);
        sendPacket(packet, false);
    }

    private byte[] buildAuthResponsePacket(boolean success, String message, String expiry) {
        byte[] msgBytes = message.getBytes(StandardCharsets.UTF_8);
        byte[] expBytes = expiry.getBytes(StandardCharsets.UTF_8);
        int msgLen = Math.min(msgBytes.length, 255);
        int expLen = Math.min(expBytes.length, 255);

        int totalLen = 4 + msgLen + expLen;
        byte[] packet = new byte[totalLen];
        packet[0] = FRAME_AUTH_RESPONSE;
        packet[1] = success ? (byte) 1 : (byte) 0;
        packet[2] = (byte) msgLen;
        packet[3] = (byte) expLen;

        if (msgLen > 0) System.arraycopy(msgBytes, 0, packet, 4, msgLen);
        if (expLen > 0) System.arraycopy(expBytes, 0, packet, 4 + msgLen, expLen);

        return packet;
    }
}