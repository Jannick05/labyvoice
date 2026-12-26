package labyvoice;

import com.sun.jna.Native;
import com.sun.jna.Pointer;
import com.sun.jna.platform.win32.BaseTSD.SIZE_T;
import com.sun.jna.win32.StdCallLibrary;
import com.sun.jna.win32.W32APIOptions;

import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.file.Path;

/** Reads a copied picture from Windows. Minecraft itself can only paste text, and it turns off Java's own way to do this. */
final class Clipboard {
    private static final int DIB = 8, FILES = 15; // formats every Windows has
    private static final long LIMIT = 128 * 1024 * 1024;

    private interface User32 extends StdCallLibrary {
        User32 API = Native.load("user32", User32.class, W32APIOptions.DEFAULT_OPTIONS);

        boolean OpenClipboard(Pointer window);

        boolean CloseClipboard();

        Pointer GetClipboardData(int format);

        int RegisterClipboardFormat(String name);
    }

    private interface Kernel32 extends StdCallLibrary {
        Kernel32 API = Native.load("kernel32", Kernel32.class, W32APIOptions.DEFAULT_OPTIONS);

        Pointer GlobalLock(Pointer memory);

        boolean GlobalUnlock(Pointer memory);

        SIZE_T GlobalSize(Pointer memory);
    }

    private interface Shell32 extends StdCallLibrary {
        Shell32 API = Native.load("shell32", Shell32.class, W32APIOptions.DEFAULT_OPTIONS);

        int DragQueryFile(Pointer files, int index, char[] name, int length);
    }

    private Clipboard() {
    }

    /** The copied picture, or the first of the copied files. Null when nothing like that is copied. Can take a moment. */
    static Pictures.Upload picture() throws IOException {
        if (!System.getProperty("os.name").startsWith("Windows")) return null;
        String file;
        byte[] png, dib;
        // Another program can be using it right now
        for (int tries = 0; !User32.API.OpenClipboard(null); tries++) {
            if (tries == 10) throw new IOException("the clipboard is busy");
            try {
                Thread.sleep(20);
            } catch (InterruptedException e) {
                throw new IOException(e);
            }
        }
        try {
            file = file(User32.API.GetClipboardData(FILES));
            png = file != null ? null : bytes(User32.API.GetClipboardData(User32.API.RegisterClipboardFormat("PNG")));
            dib = file != null || png != null ? null : bytes(User32.API.GetClipboardData(DIB));
        } finally {
            User32.API.CloseClipboard();
        }
        if (file != null) return Pictures.prepare(Path.of(file));
        return png != null ? Pictures.prepare(png) : dib != null ? Pictures.prepare(bmp(dib)) : null;
    }

    private static String file(Pointer files) {
        if (files == null) return null;
        char[] name = new char[Shell32.API.DragQueryFile(files, 0, null, 0) + 1];
        return Shell32.API.DragQueryFile(files, 0, name, name.length) == 0 ? null : Native.toString(name);
    }

    private static byte[] bytes(Pointer memory) {
        if (memory == null) return null;
        long size = Kernel32.API.GlobalSize(memory).longValue();
        if (size > LIMIT) throw new IllegalArgumentException("for stort");
        Pointer data = Kernel32.API.GlobalLock(memory);
        if (data == null) return null;
        try {
            return data.getByteArray(0, (int) size);
        } finally {
            Kernel32.API.GlobalUnlock(memory);
        }
    }

    /** Windows keeps a copied picture as a BMP file without the first 14 bytes, which say where the colors begin. */
    static byte[] bmp(byte[] dib) {
        ByteBuffer in = ByteBuffer.wrap(dib).order(ByteOrder.LITTLE_ENDIAN);
        if (dib.length < 40) throw new IllegalArgumentException("ikke et billede");
        int header = in.getInt(0), bits = in.getShort(14), compression = in.getInt(16), colors = in.getInt(32);
        if (colors == 0 && bits <= 8) colors = 1 << bits;
        int masks = header == 40 && compression == 3 ? 12 : 0;
        return ByteBuffer.allocate(14 + dib.length).order(ByteOrder.LITTLE_ENDIAN)
                .put((byte) 'B').put((byte) 'M').putInt(14 + dib.length).putInt(0).putInt(14 + header + masks + colors * 4).put(dib).array();
    }
}
