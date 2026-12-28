package com.nokoding.deck;

import android.net.ssl.SSLSockets;
import android.os.Build;

import java.io.IOException;

import javax.net.ssl.SSLSocket;

/**
 * 2.30: the one Android only call that pairing needs: exporting key material from the finished TLS 1.3 handshake
 * (RFC 5705, what adb pair uses to tie the code to this connection). Public API from Android 12 (API 31). The onn
 * box runs Android 14. Connecting to an already paired TV needs only Android 10. Not run on a TV.
 */
final class AdbCExport {
    static final int MIN_SDK = 31;

    private AdbCExport() {}

    static boolean available() { return Build.VERSION.SDK_INT >= MIN_SDK; }

    static byte[] export(SSLSocket socket) throws IOException {
        if (Build.VERSION.SDK_INT < MIN_SDK) throw new IOException("PAIRING NEEDS ANDROID 12 OR NEWER ON THE TV");
        if (!SSLSockets.isSupportedSocket(socket)) throw new IOException("THIS TV'S TLS CANNOT EXPORT KEY MATERIAL");
        return SSLSockets.exportKeyingMaterial(socket, AdbCPair.EXPORT_LABEL, null, AdbCPair.EXPORT_SIZE);
    }
}
