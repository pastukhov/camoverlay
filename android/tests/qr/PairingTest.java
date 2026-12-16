package com.local.camoverlay;

import com.google.zxing.BinaryBitmap;
import com.google.zxing.RGBLuminanceSource;
import com.google.zxing.common.BitMatrix;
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
        verify(uri);
        SetupLink link = SetupLink.create(new java.net.InetSocketAddress("192.168.1.50", 45678));
        verify(link.qr());
        if (!link.verificationCode().equals(SetupLink.parse(link.qr()).verificationCode())) {
            throw new AssertionError("Setup code mismatch");
        }
    }

    private static void verify(String uri) throws Exception {
        for (int size : new int[]{240, 360, 540}) {
            BitMatrix qr = TvPairing.matrix(uri, size);
            int[] pixels = new int[size * size];
            for (int y = 0; y < size; y++) {
                for (int x = 0; x < size; x++) pixels[y * size + x] = qr.get(x, y) ? 0xff000000 : 0xffffffff;
            }
            String decoded = new QRCodeReader().decode(new BinaryBitmap(new HybridBinarizer(
                    new RGBLuminanceSource(size, size, pixels)))).getText();
            if (!decoded.equals(uri)) {
                throw new AssertionError("Unexpected QR payload");
            }
        }
        System.out.println("TV pairing QR checks passed");
    }
}
