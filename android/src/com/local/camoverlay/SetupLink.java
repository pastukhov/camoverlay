package com.local.camoverlay;

import java.io.DataInputStream;
import java.io.DataOutputStream;
import java.io.IOException;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.net.Socket;
import java.nio.charset.StandardCharsets;
import java.security.SecureRandom;
import java.util.Arrays;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import javax.crypto.Cipher;
import javax.crypto.spec.GCMParameterSpec;
import javax.crypto.spec.SecretKeySpec;

/** One TV setup session. The QR itself is secret, never persist or log it. */
public final class SetupLink {
    public static final String PREFIX = "camoverlay://setup/v1/";
    private static final Pattern ROUTE = Pattern.compile(Pattern.quote(PREFIX)
            + "([0-9]{1,3}(?:\\.[0-9]{1,3}){3})/([0-9]{1,5})/([0-9a-f]{64})");
    private static final SecureRandom RANDOM = new SecureRandom();
    private final SecretKeySpec key;
    public final InetSocketAddress endpoint;

    private SetupLink(InetSocketAddress endpoint, byte[] secret) {
        this.endpoint = endpoint;
        key = new SecretKeySpec(secret, "AES");
    }

    public static SetupLink create(InetSocketAddress endpoint) {
        return new SetupLink(endpoint, random(32));
    }

    public String qr() {
        StringBuilder text = new StringBuilder(PREFIX).append(endpoint.getAddress().getHostAddress())
                .append('/').append(endpoint.getPort()).append('/');
        for (byte b : key.getEncoded()) text.append(Integer.toHexString((b & 255) + 256).substring(1));
        return text.toString();
    }

    public String verificationCode() {
        try {
            byte[] hash = java.security.MessageDigest.getInstance("SHA-256").digest(key.getEncoded());
            int code = java.nio.ByteBuffer.wrap(hash).getInt() & Integer.MAX_VALUE;
            return String.format(java.util.Locale.US, "%06d", code % 1000000);
        } catch (java.security.NoSuchAlgorithmException impossible) {
            throw new AssertionError(impossible);
        }
    }

    public static SetupLink parse(String text) {
        Matcher match = ROUTE.matcher(text);
        if (!match.matches()) throw new IllegalArgumentException("Неверный QR настройки");
        try {
            InetAddress ip = InetAddress.getByName(match.group(1));
            int port = Integer.parseInt(match.group(2));
            if (!ip.isSiteLocalAddress() || !ip.getHostAddress().equals(match.group(1))
                    || port < 1024 || port > 65535) throw new IOException();
            byte[] secret = new byte[32];
            for (int i = 0; i < secret.length; i++) {
                secret[i] = (byte) Integer.parseInt(match.group(3).substring(i * 2, i * 2 + 2), 16);
            }
            return new SetupLink(new InetSocketAddress(ip, port), secret);
        } catch (IOException invalid) {
            throw new IllegalArgumentException("Нужен локальный IPv4-адрес телевизора");
        }
    }

    private static byte[] random(int length) {
        byte[] bytes = new byte[length];
        RANDOM.nextBytes(bytes);
        return bytes;
    }

    // Each frame has a fresh nonce and authenticates its role and the receiver's challenge.
    private Cipher cipher(int mode, byte[] nonce, int role, byte[] challenge) throws Exception {
        Cipher cipher = Cipher.getInstance("AES/GCM/NoPadding");
        cipher.init(mode, key, new GCMParameterSpec(128, nonce));
        cipher.updateAAD(new byte[]{(byte) role});
        cipher.updateAAD(challenge);
        return cipher;
    }

    private void write(Socket socket, int role, byte[] challenge, byte[] content) throws Exception {
        byte[] nonce = random(12);
        byte[] encrypted = cipher(Cipher.ENCRYPT_MODE, nonce, role, challenge).doFinal(content);
        if (encrypted.length > 65535) throw new IOException("Setup data too large");
        DataOutputStream out = new DataOutputStream(socket.getOutputStream());
        out.writeShort(encrypted.length);
        out.write(nonce);
        out.write(encrypted);
        out.flush();
    }

    private byte[] read(Socket socket, int role, byte[] challenge) throws Exception {
        DataInputStream in = new DataInputStream(socket.getInputStream());
        byte[] encrypted = new byte[in.readUnsignedShort()];
        byte[] nonce = new byte[12];
        in.readFully(nonce);
        in.readFully(encrypted);
        return cipher(Cipher.DECRYPT_MODE, nonce, role, challenge).doFinal(encrypted);
    }

    public void send(String settings) throws Exception {
        try (Socket socket = new Socket()) {
            socket.connect(endpoint, 5000);
            socket.setSoTimeout(8000);
            byte[] phone = random(32);
            socket.getOutputStream().write(phone);
            byte[] tv = read(socket, 1, phone);
            if (tv.length != 32) throw new IOException();
            write(socket, 2, tv, settings.getBytes(StandardCharsets.UTF_8));
            if (!Arrays.equals(read(socket, 3, phone), tv)) throw new IOException();
        }
    }

    public String receive(Socket socket) throws Exception {
        socket.setSoTimeout(5000);
        byte[] phone = new byte[32];
        new DataInputStream(socket.getInputStream()).readFully(phone);
        byte[] tv = random(32);
        write(socket, 1, phone, tv);
        byte[] data = read(socket, 2, tv);
        write(socket, 3, phone, tv);
        return new String(data, StandardCharsets.UTF_8);
    }
}
