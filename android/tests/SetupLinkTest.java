package com.local.camoverlay;

import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.net.ServerSocket;
import java.net.Socket;
import java.util.concurrent.FutureTask;
import java.util.concurrent.TimeUnit;
import javax.crypto.AEADBadTagException;

public final class SetupLinkTest {
    public static void main(String[] args) throws Exception {
        SetupLink original = SetupLink.create(new InetSocketAddress("192.168.1.50", 34000));
        String qr = original.qr();
        if (!SetupLink.parse(qr).qr().equals(qr)) throw new AssertionError();
        for (String invalid : new String[]{qr.replace("192.168.1.50", "127.0.0.1"),
                qr.replace("192.168.1.50", "8.8.8.8"), qr.replace("/34000/", "/80/"), qr + "x"}) {
            try {
                SetupLink.parse(invalid);
                throw new AssertionError("Invalid endpoint accepted");
            } catch (IllegalArgumentException expected) { }
        }
        try (ServerSocket listener = new ServerSocket(0, 1, InetAddress.getLoopbackAddress())) {
            listener.setSoTimeout(5000);
            InetSocketAddress address = (InetSocketAddress) listener.getLocalSocketAddress();
            SetupLink tv = SetupLink.create(address);
            FutureTask<String> receive = new FutureTask<>(() -> {
                for (int i = 0; i < 2; i++) {
                    try (Socket client = listener.accept()) {
                        return tv.receive(client);
                    } catch (java.io.EOFException rejected) {
                        // A client with a different QR must close before sending any settings.
                    }
                }
                throw new AssertionError("No valid transfer");
            });
            new Thread(receive).start();
            try {
                SetupLink.create(address).send("wrong key");
                throw new AssertionError("Wrong QR accepted");
            } catch (AEADBadTagException expected) { }
            String settings = "{\"password\":\"пароль\"}";
            tv.send(settings);
            if (!settings.equals(receive.get(6, TimeUnit.SECONDS))) throw new AssertionError();
        }
        System.out.println("Local setup handshake and encrypted transfer passed");
    }
}
