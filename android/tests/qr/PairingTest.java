package com.local.camoverlay;

import com.google.zxing.BinaryBitmap;
import com.google.zxing.RGBLuminanceSource;
import com.google.zxing.common.HybridBinarizer;
import com.google.zxing.qrcode.QRCodeReader;

public final class PairingTest {
    public static void main(String[] args) throws Exception {
        if (TvPairing.uri("", 1883, false, "tv") != null
                || TvPairing.uri("broker", 1883, false, "ТВ зал") != null
                || TvPairing.uri("broker", 65536, false, "tv") != null) {
            throw new AssertionError("Invalid pairing route accepted");
        }
        String uri = TvPairing.uri("2001:db8::3", 8883, true, "guest-tv");
        for (int size : new int[]{240, 360, 540}) {
            verify(uri, size);
            SetupLink link = TvPairing.readableLink(new java.net.InetSocketAddress("192.168.1.50", 45678), size);
            verify(link.qr(), size);
            if (!link.verificationCode().equals(SetupLink.parse(link.qr()).verificationCode())) {
                throw new AssertionError("Setup code mismatch");
            }
        }
        System.out.println("TV pairing QR checks passed");
    }

    private static void verify(String uri, int size) throws Exception {
        int[] pixels = TvPairing.pixels(uri, size);
        String decoded = new QRCodeReader().decode(new BinaryBitmap(new HybridBinarizer(
                new RGBLuminanceSource(size, size, pixels)))).getText();
        if (!decoded.equals(uri)) throw new AssertionError("Unexpected QR payload");
    }
}
