package com.local.camoverlay;

import com.google.zxing.BarcodeFormat;
import com.google.zxing.BinaryBitmap;
import com.google.zxing.ReaderException;
import com.google.zxing.RGBLuminanceSource;
import com.google.zxing.common.HybridBinarizer;
import com.google.zxing.qrcode.QRCodeReader;
import java.net.InetSocketAddress;
import com.google.zxing.WriterException;
import com.google.zxing.common.BitMatrix;
import com.google.zxing.qrcode.QRCodeWriter;

import java.io.UnsupportedEncodingException;
import java.net.URLEncoder;

/** Public broker routes and private, temporary setup codes. */
final class TvPairing {
  static String uri(String host, int port, boolean tls, String device) {
    if (host == null || !host.matches("[A-Za-z0-9.\\[\\]:_-]{1,253}")
        || port < 1 || port > 65535 || !OverlayStyle.validId(device)) return null;
    try {
      return "camoverlay://pair?host=" + URLEncoder.encode(host, "UTF-8") + "&port=" + port
          + "&tls=" + tls + "&device=" + URLEncoder.encode(device, "UTF-8");
    } catch (UnsupportedEncodingException impossible) {
      throw new AssertionError(impossible);
    }
  }

  static BitMatrix matrix(String payload, int size) throws WriterException {
    return new QRCodeWriter().encode(payload, BarcodeFormat.QR_CODE, size, size);
  }

  static int[] pixels(String payload, int size) throws WriterException {
    BitMatrix qr = matrix(payload, size);
    if (qr.getWidth() != size || qr.getHeight() != size) throw new WriterException();
    int[] pixels = new int[size * size];
    for (int y = 0; y < size; y++) {
      for (int x = 0; x < size; x++) pixels[y * size + x] = qr.get(x, y) ? 0xff000000 : 0xffffffff;
    }
    return pixels;
  }

  static SetupLink readableLink(InetSocketAddress endpoint, int size) throws WriterException {
    for (int attempt = 0; attempt < 16; attempt++) {
      SetupLink link = SetupLink.create(endpoint);
      String text = link.qr();
      RGBLuminanceSource source = new RGBLuminanceSource(size, size, pixels(text, size));
      try {
        if (text.equals(new QRCodeReader().decode(new BinaryBitmap(new HybridBinarizer(source))).getText())) {
          return link;
        }
      } catch (ReaderException unreadable) {
        // A different random key changes the module pattern and detector alignment.
      }
    }
    throw new WriterException();
  }

  private TvPairing() { }
}
